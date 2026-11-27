-- ============================================================================
-- Mediary (BIL372) — Idil Tolunay
-- 04_idil_view_and_analytics.sql
--
-- Contains:
--   1. SQL View: v_media_catalog_enriched
--   2. Analytical Query 1: Genre & Media Type Leaderboard (5-table JOIN + GROUP BY/HAVING + Window DENSE_RANK)
--   3. Analytical Query 2: Most-Curated Above-Average Titles Across Custom Lists (4-table JOIN + Correlated Subquery + GROUP BY/HAVING)
--   4. Disjoint + Total Specialization Integrity Audit Queries (Section 7.1)
-- ============================================================================

USE mediary_db;

-- ----------------------------------------------------------------------------
-- 1. VIEW (Idil's 1 required SQL VIEW)
-- Unifies MEDIA with all 3 disjoint subtype tables (MOVIE, TV_SHOW, BOOK)
-- and counts how many custom lists feature each title.
-- ----------------------------------------------------------------------------
CREATE OR REPLACE VIEW v_media_catalog_enriched AS
SELECT
    m.media_id,
    m.title,
    m.media_type,
    m.release_year,
    m.genre,
    m.average_rating,
    m.total_vote_count,
    mv.director,
    mv.duration_minutes,
    tv.season_count,
    tv.episode_count,
    b.author,
    b.publisher,
    b.page_count,
    COALESCE(lc.list_appearances, 0) AS list_appearances
FROM media m
LEFT JOIN movie mv ON mv.media_id = m.media_id
LEFT JOIN tv_show tv ON tv.media_id = m.media_id
LEFT JOIN book b ON b.media_id = m.media_id
LEFT JOIN (
    SELECT media_id, COUNT(*) AS list_appearances
    FROM list_item
    GROUP BY media_id
) lc ON lc.media_id = m.media_id;

-- Quick verification of the view
SELECT media_id, title, media_type, genre, average_rating, list_appearances
FROM v_media_catalog_enriched
ORDER BY list_appearances DESC, title ASC
LIMIT 10;

-- ----------------------------------------------------------------------------
-- 2. ANALYTICAL QUERY 1 (Idil)
-- Genre & Media Type Performance Leaderboard
-- Demonstrates: 5-table JOIN (media + movie + tv_show + book + list_item),
--               GROUP BY, HAVING, and Window Function (DENSE_RANK() OVER PARTITION BY).
-- ----------------------------------------------------------------------------
SELECT
    m.media_type,
    m.genre,
    COUNT(DISTINCT m.media_id) AS title_count,
    ROUND(AVG(m.average_rating), 2) AS avg_genre_rating,
    COUNT(li.list_id) AS total_list_inclusions,
    ROUND(AVG(mv.duration_minutes), 1) AS avg_movie_minutes,
    ROUND(AVG(tv.season_count), 1) AS avg_tv_seasons,
    ROUND(AVG(b.page_count), 1) AS avg_book_pages,
    DENSE_RANK() OVER (
        PARTITION BY m.media_type
        ORDER BY AVG(m.average_rating) DESC, COUNT(li.list_id) DESC
    ) AS genre_rank_in_type
FROM media m
LEFT JOIN movie mv ON mv.media_id = m.media_id
LEFT JOIN tv_show tv ON tv.media_id = m.media_id
LEFT JOIN book b ON b.media_id = m.media_id
LEFT JOIN list_item li ON li.media_id = m.media_id
WHERE m.genre IS NOT NULL
GROUP BY m.media_type, m.genre
HAVING COUNT(DISTINCT m.media_id) >= 5
ORDER BY m.media_type ASC, genre_rank_in_type ASC;

-- ----------------------------------------------------------------------------
-- 3. ANALYTICAL QUERY 2 (Idil)
-- Most-Curated Above-Average Titles Across Distinct Users' Custom Lists
-- Demonstrates: 4-table JOIN (media + list_item + custom_list + app_user),
--               Correlated Subquery (comparing title rating against its own media_type mean),
--               GROUP BY, and HAVING.
-- ----------------------------------------------------------------------------
SELECT
    m.media_id,
    m.title,
    m.media_type,
    m.genre,
    m.release_year,
    m.average_rating,
    COUNT(DISTINCT cl.list_id) AS list_count,
    COUNT(DISTINCT u.user_id) AS distinct_curators
FROM media m
JOIN list_item li ON li.media_id = m.media_id
JOIN custom_list cl ON cl.list_id = li.list_id
JOIN app_user u ON u.user_id = cl.user_id
WHERE m.average_rating > (
    SELECT AVG(m2.average_rating)
    FROM media m2
    WHERE m2.media_type = m.media_type
      AND m2.average_rating > 0
)
GROUP BY m.media_id, m.title, m.media_type, m.genre, m.release_year, m.average_rating
HAVING COUNT(DISTINCT u.user_id) >= 3
ORDER BY distinct_curators DESC, list_count DESC, m.average_rating DESC
LIMIT 20;

-- ----------------------------------------------------------------------------
-- 4. DISJOINT + TOTAL SPECIALIZATION INTEGRITY AUDIT (Section 7.1)
-- All 3 queries MUST return 0 rows on a healthy database.
-- ----------------------------------------------------------------------------

-- 4a. Total specialization violation: media row with NO subtype row at all
SELECT m.media_id, m.title, m.media_type
FROM media m
LEFT JOIN movie mv ON mv.media_id = m.media_id
LEFT JOIN tv_show tv ON tv.media_id = m.media_id
LEFT JOIN book b ON b.media_id = m.media_id
WHERE mv.media_id IS NULL
  AND tv.media_id IS NULL
  AND b.media_id IS NULL;

-- 4b. Disjoint specialization violation: media row present in MORE THAN ONE subtype table
SELECT m.media_id, m.title, m.media_type
FROM media m
LEFT JOIN movie mv ON mv.media_id = m.media_id
LEFT JOIN tv_show tv ON tv.media_id = m.media_id
LEFT JOIN book b ON b.media_id = m.media_id
WHERE ((mv.media_id IS NOT NULL) + (tv.media_id IS NOT NULL) + (b.media_id IS NOT NULL)) > 1;

-- 4c. Type-mismatch violation: media_type disagrees with populated subtype table
SELECT m.media_id, m.title, m.media_type
FROM media m
LEFT JOIN movie mv ON mv.media_id = m.media_id
LEFT JOIN tv_show tv ON tv.media_id = m.media_id
LEFT JOIN book b ON b.media_id = m.media_id
WHERE (m.media_type = 'Movie'   AND (mv.media_id IS NULL OR tv.media_id IS NOT NULL OR b.media_id IS NOT NULL))
   OR (m.media_type = 'TV_Show' AND (tv.media_id IS NULL OR mv.media_id IS NOT NULL OR b.media_id IS NOT NULL))
   OR (m.media_type = 'Book'    AND (b.media_id  IS NULL OR mv.media_id IS NOT NULL OR tv.media_id IS NOT NULL));
