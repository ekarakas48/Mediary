USE mediary_test_db;

-- One row per user and media type represented in their library.
-- Keeping rating_count alongside average_rating makes unrated groups explicit.
CREATE OR REPLACE VIEW v_library_activity AS
SELECT u.user_id, u.username, m.media_type,
       COUNT(*) AS entries,
       SUM(r.status = 'Finished') AS finished_entries,
       SUM(r.status = 'In_Progress') AS in_progress_entries,
       SUM(r.status IN ('Plan_to_Read', 'Plan_to_Watch')) AS planned_entries,
       COUNT(r.rating) AS rating_count,
       ROUND(AVG(r.rating), 2) AS average_rating,
       MAX(r.created_at) AS last_logged_at
FROM review r JOIN app_user u ON u.user_id = r.user_id
JOIN media m ON m.media_id = r.media_id
GROUP BY u.user_id, u.username, m.media_type;
