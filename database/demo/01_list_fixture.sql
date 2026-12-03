USE mediary_demo_db;

-- Reuse the reviews fixture's owners and titles so curation uses review-derived scores.
-- 150 owners × 10 lists × 10 distinct titles. Deterministic names and membership
-- permit a retry after a successful load without adding rows.
START TRANSACTION;
INSERT INTO custom_list (user_id, list_name, description, created_at)
WITH digits AS (
    SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3
    UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL
    SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9
)
SELECT u.user_id, CONCAT('Live Demo List ', d.n), '[MEDIARY_LIVE_DEMO_V1]',
       TIMESTAMPADD(DAY, d.n, '2026-01-01')
FROM app_user u CROSS JOIN digits d
WHERE u.username REGEXP '^(ece|idil)_fixture_[0-9]+$'
  AND u.password_hash = 'disabled-synthetic-account'
  AND u.email = CONCAT(u.username, '@example.test')
  AND CAST(SUBSTRING_INDEX(u.username, '_', -1) AS UNSIGNED) < 150
  AND NOT EXISTS (
      SELECT 1 FROM custom_list l WHERE l.user_id = u.user_id
      AND l.description = '[MEDIARY_LIVE_DEMO_V1]'
      AND l.list_name = CONCAT('Live Demo List ', d.n)
  );
SET @lists_inserted = ROW_COUNT();

INSERT INTO list_item (list_id, media_id, added_at)
WITH digits AS (
    SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3
    UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL
    SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9
), desired AS (
    SELECT l.list_id, l.created_at,
        MOD(CAST(SUBSTRING_INDEX(u.username, '_', -1) AS UNSIGNED) * 37
          + CAST(SUBSTRING_INDEX(l.list_name, ' ', -1) AS UNSIGNED) * 70 + d.n * 7, 1000) AS title_number
    FROM custom_list l JOIN app_user u ON u.user_id = l.user_id CROSS JOIN digits d
    WHERE l.description = '[MEDIARY_LIVE_DEMO_V1]'
)
SELECT d.list_id, m.media_id, d.created_at
FROM desired d JOIN media m
  ON m.title = CONCAT(IF(MOD(d.title_number, 2) = 0, 'ECE', 'IDIL'), ' Fixture Title ', d.title_number)
 AND m.summary = '[ECE_REVIEW_FIXTURE_V1]'
LEFT JOIN list_item li ON li.list_id = d.list_id AND li.media_id = m.media_id
WHERE li.media_id IS NULL;
SET @items_inserted = ROW_COUNT();
COMMIT;
SELECT @lists_inserted AS lists_inserted, @items_inserted AS items_inserted;
