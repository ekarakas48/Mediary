-- ============================================================================
-- Mediary (BIL372) — Live Demo Complex (Non-Trivial) Analytical Queries
-- Author: Idil Tolunay
-- Tool:   MySQL Workbench 8.0+ (click inside any query and press Ctrl+Enter)
--
-- Satisfies BIL372 Proje Rehberi ("karmaşık (non-trivial) sorgular"):
--   * 5 distinct analytical queries (brand-new, separate from report Q1-Q5)
--   * Every query joins 4-7 tables (>= 3 tables each)
--   * Subqueries (correlated subqueries, EXISTS, scalar subqueries, CTEs)
--   * GROUP BY / HAVING
--   * Window Functions (RANK, DENSE_RANK, ROW_NUMBER, NTILE, LAG, SUM/AVG OVER)
--   * Execution Plan (EXPLAIN / EXPLAIN ANALYZE) index-impact demonstration
--
-- Database selector (uncomment the one you want to demo on):
--   * mediary_db      -> live web app database
--   * mediary_test_db -> 250,000+ review benchmark database
-- ============================================================================

USE mediary_db;
-- USE mediary_test_db;


-- ============================================================================
-- DEMO QUERY 1: Top Directors Whose Movies Outperform Their Own Genre Average
-- ----------------------------------------------------------------------------
-- Rubric features:
--   * 4-table JOIN: movie + media + review + app_user
--   * Correlated subquery in WHERE (movie rating vs. its own genre average)
--   * GROUP BY / HAVING
--   * Window Functions: RANK() OVER (...) and delta vs. overall director mean
-- ============================================================================
WITH director_stats AS (
    SELECT
        mv.director,
        COUNT(DISTINCT m.media_id) AS qualifying_movies,
        COUNT(r.review_id) AS total_reviews,
        COUNT(DISTINCT u.user_id) AS distinct_reviewers,
        ROUND(AVG(r.rating), 2) AS avg_review_rating,
        ROUND(AVG(mv.duration_minutes), 1) AS avg_runtime_min
    FROM movie mv
    JOIN media m ON m.media_id = mv.media_id
    JOIN review r ON r.media_id = m.media_id
    JOIN app_user u ON u.user_id = r.user_id
    WHERE r.rating IS NOT NULL
      AND m.average_rating >= (
          SELECT AVG(m2.average_rating)
          FROM media m2
          WHERE m2.media_type = 'Movie'
            AND m2.genre = m.genre
            AND m2.average_rating > 0
      )
    GROUP BY mv.director
    HAVING COUNT(r.review_id) >= 1
)
SELECT
    director,
    qualifying_movies,
    total_reviews,
    distinct_reviewers,
    avg_review_rating,
    avg_runtime_min,
    RANK() OVER (
        ORDER BY avg_review_rating DESC, total_reviews DESC
    ) AS director_rank,
    ROUND(
        avg_review_rating - AVG(avg_review_rating) OVER (),
        2
    ) AS delta_vs_director_mean
FROM director_stats
ORDER BY director_rank ASC, director ASC
LIMIT 20;


-- ============================================================================
-- DEMO QUERY 2: Power Curators Who Also Write High-Rated Completed Reviews
-- ----------------------------------------------------------------------------
-- Rubric features:
--   * 4-table JOIN: app_user + custom_list + list_item + media
--   * Correlated EXISTS subquery on review (5 tables touched total)
--   * GROUP BY / HAVING
--   * Window Functions: ROW_NUMBER() OVER (...) and share-of-total percentage
-- ============================================================================
WITH curator_stats AS (
    SELECT
        u.user_id,
        u.username,
        COUNT(DISTINCT cl.list_id) AS list_count,
        COUNT(DISTINCT li.media_id) AS unique_titles_curated,
        COUNT(DISTINCT m.media_type) AS media_types_covered,
        ROUND(AVG(m.average_rating), 2) AS avg_curated_title_rating
    FROM app_user u
    JOIN custom_list cl ON cl.user_id = u.user_id
    JOIN list_item li ON li.list_id = cl.list_id
    JOIN media m ON m.media_id = li.media_id
    WHERE EXISTS (
        SELECT 1
        FROM review r
        WHERE r.user_id = u.user_id
          AND r.status = 'Finished'
          AND r.rating >= 7
    )
    GROUP BY u.user_id, u.username
    HAVING COUNT(DISTINCT li.media_id) >= 1
)
SELECT
    ROW_NUMBER() OVER (
        ORDER BY unique_titles_curated DESC, list_count DESC, username ASC
    ) AS curator_rank,
    user_id,
    username,
    list_count,
    unique_titles_curated,
    media_types_covered,
    avg_curated_title_rating,
    ROUND(
        100.0 * unique_titles_curated / SUM(unique_titles_curated) OVER (),
        2
    ) AS share_of_curated_pct
FROM curator_stats
ORDER BY curator_rank ASC
LIMIT 20;


-- ============================================================================
-- DEMO QUERY 3: TV Show Binge-Completion Analysis by Decade & Episode Tier
-- ----------------------------------------------------------------------------
-- Rubric features:
--   * 4-table JOIN: tv_show + media + review + app_user
--   * CTE + Scalar Subquery in HAVING (compares tier avg against global avg)
--   * GROUP BY / HAVING
--   * Window Function: DENSE_RANK() OVER (PARTITION BY release_decade ...)
-- ============================================================================
WITH tv_tiers AS (
    SELECT
        FLOOR(m.release_year / 10) * 10 AS release_decade,
        CASE
            WHEN tv.episode_count < 20 THEN 'Short (<20 eps)'
            WHEN tv.episode_count <= 60 THEN 'Medium (20-60 eps)'
            ELSE 'Long (>60 eps)'
        END AS length_tier,
        m.media_id,
        r.review_id,
        r.status,
        r.rating,
        u.user_id
    FROM tv_show tv
    JOIN media m ON m.media_id = tv.media_id
    JOIN review r ON r.media_id = m.media_id
    JOIN app_user u ON u.user_id = r.user_id
    WHERE m.release_year IS NOT NULL
)
SELECT
    release_decade,
    length_tier,
    COUNT(DISTINCT media_id) AS show_count,
    COUNT(review_id) AS total_entries,
    COUNT(DISTINCT user_id) AS unique_viewers,
    ROUND(
        100.0 * SUM(CASE WHEN status = 'Finished' THEN 1 ELSE 0 END) / COUNT(review_id),
        2
    ) AS completion_rate_pct,
    ROUND(AVG(rating), 2) AS avg_tier_rating,
    DENSE_RANK() OVER (
        PARTITION BY release_decade
        ORDER BY AVG(rating) DESC, COUNT(review_id) DESC
    ) AS tier_rank_in_decade
FROM tv_tiers
GROUP BY release_decade, length_tier
HAVING COUNT(review_id) >= 1
   AND AVG(rating) >= (
       SELECT AVG(r2.rating) * 0.85
       FROM review r2
       WHERE r2.rating IS NOT NULL
   )
ORDER BY release_decade DESC, tier_rank_in_decade ASC;


-- ============================================================================
-- DEMO QUERY 4: Book Publisher & Author Prestige Ranking (Reviews + List Saves)
-- ----------------------------------------------------------------------------
-- Rubric features:
--   * 5-table JOIN: book + media + review + app_user + aggregated list_item
--   * CTE + Scalar Subquery in WHERE (beats overall Book review average)
--   * GROUP BY / HAVING (two-stage aggregation avoids review/list fan-out)
--   * Window Functions: DENSE_RANK() and LAG() partitioned by publisher
-- ============================================================================
WITH book_list_counts AS (
    SELECT media_id, COUNT(DISTINCT list_id) AS list_saves
    FROM list_item
    GROUP BY media_id
),
book_metrics AS (
    SELECT
        b.media_id,
        COALESCE(b.publisher, 'Independent') AS publisher,
        b.author,
        b.page_count,
        COUNT(r.review_id) AS book_reviews,
        COUNT(DISTINCT u.user_id) AS book_readers,
        SUM(r.rating) AS rating_sum,
        COALESCE(MAX(blc.list_saves), 0) AS list_saves
    FROM book b
    JOIN media m ON m.media_id = b.media_id
    JOIN review r ON r.media_id = m.media_id
    JOIN app_user u ON u.user_id = r.user_id
    LEFT JOIN book_list_counts blc ON blc.media_id = m.media_id
    WHERE r.rating IS NOT NULL
    GROUP BY b.media_id, COALESCE(b.publisher, 'Independent'), b.author, b.page_count
),
author_stats AS (
    SELECT
        publisher,
        author,
        COUNT(media_id) AS book_count,
        ROUND(AVG(page_count), 0) AS avg_pages,
        SUM(book_reviews) AS rated_reviews,
        SUM(book_readers) AS total_reader_entries,
        ROUND(SUM(rating_sum) / SUM(book_reviews), 2) AS avg_reader_rating,
        SUM(list_saves) AS total_list_saves
    FROM book_metrics
    GROUP BY publisher, author
    HAVING SUM(book_reviews) >= 1
)
SELECT
    publisher,
    author,
    book_count,
    avg_pages,
    rated_reviews,
    total_reader_entries,
    avg_reader_rating,
    total_list_saves,
    DENSE_RANK() OVER (
        PARTITION BY publisher
        ORDER BY avg_reader_rating DESC, rated_reviews DESC
    ) AS author_rank_in_publisher,
    ROUND(
        avg_reader_rating - LAG(avg_reader_rating) OVER (
            PARTITION BY publisher
            ORDER BY avg_reader_rating DESC, rated_reviews DESC
        ),
        2
    ) AS rating_gap_from_rank_above
FROM author_stats
WHERE avg_reader_rating >= (
    SELECT AVG(r2.rating)
    FROM review r2
    JOIN media m2 ON m2.media_id = r2.media_id
    WHERE m2.media_type = 'Book'
      AND r2.rating IS NOT NULL
)
ORDER BY publisher ASC, author_rank_in_publisher ASC, author ASC
LIMIT 30;


-- ============================================================================
-- DEMO QUERY 5: Hidden Gems Across All 3 Subtypes
--   (High-rated titles saved to lists, with below-average vote counts)
-- ----------------------------------------------------------------------------
-- Rubric features:
--   * 7 tables touched: media + movie + tv_show + book + list_item + custom_list + review (CTE)
--   * 2 Correlated Subqueries in WHERE (rating >= type avg AND votes <= type avg)
--   * GROUP BY / HAVING
--   * Window Functions: NTILE(4) quartile + ROW_NUMBER() per media_type
-- ============================================================================
WITH review_summary AS (
    SELECT
        media_id,
        COUNT(*) AS review_rows,
        SUM(CASE WHEN status = 'Finished' THEN 1 ELSE 0 END) AS finished_count,
        ROUND(AVG(rating), 2) AS live_review_avg
    FROM review
    GROUP BY media_id
)
SELECT
    m.media_type,
    m.media_id,
    m.title,
    m.genre,
    m.release_year,
    COALESCE(mv.director, b.author, CONCAT(tv.season_count, ' seasons')) AS creator_or_format,
    m.average_rating,
    m.total_vote_count,
    COALESCE(rs.review_rows, 0) AS review_rows,
    COUNT(DISTINCT cl.list_id) AS custom_list_count,
    COUNT(DISTINCT cl.user_id) AS distinct_curators,
    NTILE(4) OVER (
        PARTITION BY m.media_type
        ORDER BY m.average_rating DESC
    ) AS rating_quartile,
    ROW_NUMBER() OVER (
        PARTITION BY m.media_type
        ORDER BY COUNT(DISTINCT cl.list_id) DESC, m.average_rating DESC, m.media_id ASC
    ) AS hidden_gem_rank
FROM media m
LEFT JOIN movie mv ON mv.media_id = m.media_id
LEFT JOIN tv_show tv ON tv.media_id = m.media_id
LEFT JOIN book b ON b.media_id = m.media_id
JOIN list_item li ON li.media_id = m.media_id
JOIN custom_list cl ON cl.list_id = li.list_id
LEFT JOIN review_summary rs ON rs.media_id = m.media_id
WHERE m.average_rating >= (
    SELECT AVG(m2.average_rating)
    FROM media m2
    WHERE m2.media_type = m.media_type
      AND m2.average_rating > 0
)
  AND m.total_vote_count <= (
      SELECT AVG(m3.total_vote_count)
      FROM media m3
      WHERE m3.media_type = m.media_type
  )
GROUP BY
    m.media_type, m.media_id, m.title, m.genre, m.release_year,
    mv.director, b.author, tv.season_count,
    m.average_rating, m.total_vote_count, rs.review_rows
HAVING COUNT(DISTINCT cl.list_id) >= 1
ORDER BY m.media_type ASC, hidden_gem_rank ASC
LIMIT 30;


-- ============================================================================
-- SECTION B: LIVE EXECUTION PLAN (INDEX IMPACT) IN MYSQL WORKBENCH
-- ----------------------------------------------------------------------------
-- Tips in MySQL Workbench:
--   1. Run SHOW INDEX first to verify your secondary indexes exist.
--      (If missing, run database/05_idil_catalog_list_indexes.sql first.)
--   2. Run EXPLAIN ANALYZE to see exact cost & execution time in ms.
--   3. Or highlight a SELECT and press Ctrl+Alt+X for Visual Explain!
--   4. IGNORE INDEX shows "before vs. after index" live WITHOUT dropping
--      indexes during the demo.
-- ============================================================================

SHOW INDEX FROM media;
SHOW INDEX FROM list_item;

-- 1a. WITHOUT secondary index (forces Full Table Scan on media)
EXPLAIN ANALYZE
SELECT
    m.media_id,
    m.title,
    m.genre,
    m.release_year,
    m.average_rating,
    COUNT(DISTINCT cl.list_id) AS list_count
FROM media m IGNORE INDEX (idx_media_type_genre_year_rating)
JOIN list_item li ON li.media_id = m.media_id
JOIN custom_list cl ON cl.list_id = li.list_id
WHERE m.media_type = 'Movie'
  AND m.genre = 'Sci-Fi'
  AND m.release_year >= 2000
  AND m.average_rating >= 7.00
GROUP BY m.media_id, m.title, m.genre, m.release_year, m.average_rating
ORDER BY m.average_rating DESC
LIMIT 20;

-- 1b. WITH secondary indexes (idx_media_type_genre_year_rating + idx_list_item_media_list)
EXPLAIN ANALYZE
SELECT
    m.media_id,
    m.title,
    m.genre,
    m.release_year,
    m.average_rating,
    COUNT(DISTINCT cl.list_id) AS list_count
FROM media m
JOIN list_item li ON li.media_id = m.media_id
JOIN custom_list cl ON cl.list_id = li.list_id
WHERE m.media_type = 'Movie'
  AND m.genre = 'Sci-Fi'
  AND m.release_year >= 2000
  AND m.average_rating >= 7.00
GROUP BY m.media_id, m.title, m.genre, m.release_year, m.average_rating
ORDER BY m.average_rating DESC
LIMIT 20;

-- 2a. (For mediary_test_db with 250K+ reviews) WITHOUT review index
-- EXPLAIN ANALYZE
-- SELECT m.media_type, COUNT(*) AS finished_reviews, ROUND(AVG(r.rating), 2) AS avg_rating
-- FROM review r IGNORE INDEX (idx_review_status_date_media_user_rating)
-- JOIN media m ON m.media_id = r.media_id
-- JOIN app_user u ON u.user_id = r.user_id
-- WHERE r.status = 'Finished'
--   AND r.created_at >= '2026-11-01'
--   AND r.created_at < '2026-12-01'
-- GROUP BY m.media_type;

-- 2b. (For mediary_test_db with 250K+ reviews) WITH review index
-- EXPLAIN ANALYZE
-- SELECT m.media_type, COUNT(*) AS finished_reviews, ROUND(AVG(r.rating), 2) AS avg_rating
-- FROM review r
-- JOIN media m ON m.media_id = r.media_id
-- JOIN app_user u ON u.user_id = r.user_id
-- WHERE r.status = 'Finished'
--   AND r.created_at >= '2026-11-01'
--   AND r.created_at < '2026-12-01'
-- GROUP BY m.media_type;
