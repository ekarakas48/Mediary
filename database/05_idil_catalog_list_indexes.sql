-- ============================================================================
-- Mediary (BIL372) — Idil Tolunay
-- 05_idil_catalog_list_indexes.sql
--
-- Catalog & Custom Lists secondary indexes + EXPLAIN / EXPLAIN ANALYZE queries
-- for before/after performance comparison.
-- ============================================================================

USE mediary_db;

-- ----------------------------------------------------------------------------
-- A. CREATE INDEXES (Idil's Catalog & Custom Lists indexes)
-- ----------------------------------------------------------------------------

-- 1. Accelerates GET /api/media filtering & sorting by (media_type, genre, release_year, average_rating)
--    and Analytical Query 1 (genre leaderboard by media_type).
CREATE INDEX idx_media_type_genre_year_rating
    ON media (media_type, genre, release_year, average_rating);

-- 2. Accelerates reverse lookups by media_id in list_item (PK is (list_id, media_id)),
--    v_media_catalog_enriched aggregation, and Analytical Query 2.
CREATE INDEX idx_list_item_media_list
    ON list_item (media_id, list_id);

-- 3. Accelerates GET /api/lists (WHERE user_id = ? ORDER BY created_at DESC).
CREATE INDEX idx_custom_list_user_created
    ON custom_list (user_id, created_at);

-- ----------------------------------------------------------------------------
-- B. VERIFY INDEXES EXIST
-- ----------------------------------------------------------------------------
SHOW INDEX FROM media;
SHOW INDEX FROM list_item;
SHOW INDEX FROM custom_list;

-- ----------------------------------------------------------------------------
-- C. EXPLAIN ANALYZE BENCHMARK QUERIES (run BEFORE and AFTER creating indexes)
-- ----------------------------------------------------------------------------

-- Benchmark 1: Catalog filtered browse (GET /api/media?media_type=Movie&genre=Sci-Fi&year_from=2000&min_rating=7)
EXPLAIN ANALYZE
SELECT media_id, title, release_year, genre, media_type, average_rating
FROM media
WHERE media_type = 'Movie'
  AND genre = 'Sci-Fi'
  AND release_year >= 2000
  AND average_rating >= 7.00
ORDER BY average_rating DESC
LIMIT 50;

-- Benchmark 2: Reverse lookup of list appearances for a media title / Analytical Query 2
EXPLAIN ANALYZE
SELECT
    m.media_id,
    m.title,
    m.media_type,
    COUNT(DISTINCT cl.list_id) AS list_count,
    COUNT(DISTINCT u.user_id) AS distinct_curators
FROM media m
JOIN list_item li ON li.media_id = m.media_id
JOIN custom_list cl ON cl.list_id = li.list_id
JOIN app_user u ON u.user_id = cl.user_id
WHERE m.media_type = 'Movie'
  AND m.genre = 'Sci-Fi'
  AND m.average_rating >= 8.00
GROUP BY m.media_id, m.title, m.media_type
HAVING COUNT(DISTINCT u.user_id) >= 3
ORDER BY distinct_curators DESC, list_count DESC
LIMIT 20;

-- Benchmark 3: User's custom lists sorted newest first (GET /api/lists)
EXPLAIN ANALYZE
SELECT cl.list_id, cl.list_name, cl.description, cl.created_at
FROM custom_list cl
WHERE cl.user_id = (SELECT MIN(user_id) FROM custom_list)
ORDER BY cl.created_at DESC;
