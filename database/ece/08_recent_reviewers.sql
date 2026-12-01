-- Most active reviewers with at least two rated completions in a fixed week.
WITH activity AS (
    SELECT u.user_id, u.username, COUNT(*) AS rated_completions,
           COUNT(DISTINCT m.media_type) AS formats, ROUND(AVG(r.rating), 2) AS average_rating
    FROM review r JOIN app_user u ON u.user_id = r.user_id
    JOIN media m ON m.media_id = r.media_id
    WHERE r.status = 'Finished' AND r.rating IS NOT NULL
      AND r.created_at >= '2026-11-15' AND r.created_at < '2026-11-22'
    GROUP BY u.user_id, u.username
    HAVING COUNT(*) >= 2
)
SELECT DENSE_RANK() OVER (ORDER BY rated_completions DESC, formats DESC) AS activity_rank,
       username, rated_completions, formats, average_rating
FROM activity
ORDER BY activity_rank, username
LIMIT 8;
