USE mediary_demo_db;

WITH table_counts AS (
    SELECT 'app_user' AS table_name, COUNT(*) AS rows_loaded FROM app_user
    UNION ALL SELECT 'media', COUNT(*) FROM media
    UNION ALL SELECT 'movie', COUNT(*) FROM movie
    UNION ALL SELECT 'tv_show', COUNT(*) FROM tv_show
    UNION ALL SELECT 'book', COUNT(*) FROM book
    UNION ALL SELECT 'review', COUNT(*) FROM review
    UNION ALL SELECT 'custom_list', COUNT(*) FROM custom_list
    UNION ALL SELECT 'list_item', COUNT(*) FROM list_item
)
SELECT table_name, rows_loaded FROM table_counts
UNION ALL SELECT 'TOTAL', SUM(rows_loaded) FROM table_counts;

SELECT TABLE_NAME, CONSTRAINT_NAME, REFERENCED_TABLE_NAME
FROM information_schema.REFERENTIAL_CONSTRAINTS
WHERE CONSTRAINT_SCHEMA = DATABASE()
ORDER BY TABLE_NAME, CONSTRAINT_NAME;

SHOW INDEX FROM review WHERE Key_name = 'uq_review_user_media';
SHOW INDEX FROM list_item WHERE Key_name = 'PRIMARY';

SELECT
    (SELECT COUNT(*) FROM custom_list cl LEFT JOIN app_user u USING (user_id)
     WHERE u.user_id IS NULL) AS orphan_lists,
    (SELECT COUNT(*) FROM list_item li LEFT JOIN custom_list cl USING (list_id)
     LEFT JOIN media m ON m.media_id = li.media_id
     WHERE cl.list_id IS NULL OR m.media_id IS NULL) AS orphan_list_items,
    (SELECT COUNT(*) FROM (
        SELECT cl.list_id FROM custom_list cl LEFT JOIN list_item li USING (list_id)
        GROUP BY cl.list_id HAVING COUNT(li.media_id) <> 10
     ) unexpected) AS lists_without_ten_titles,
    (SELECT COUNT(*) FROM media m LEFT JOIN movie mv USING (media_id)
     LEFT JOIN tv_show tv USING (media_id) LEFT JOIN book b USING (media_id)
     WHERE (mv.media_id IS NOT NULL) <> (m.media_type = 'Movie')
        OR (tv.media_id IS NOT NULL) <> (m.media_type = 'TV_Show')
        OR (b.media_id IS NOT NULL) <> (m.media_type = 'Book')) AS subtype_mismatches,
    (SELECT COUNT(*) FROM movie mv LEFT JOIN media m USING (media_id) WHERE m.media_id IS NULL)
    + (SELECT COUNT(*) FROM tv_show tv LEFT JOIN media m USING (media_id) WHERE m.media_id IS NULL)
    + (SELECT COUNT(*) FROM book b LEFT JOIN media m USING (media_id) WHERE m.media_id IS NULL)
    AS orphan_subtypes;
