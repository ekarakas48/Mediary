-- Four-week, vote-weighted rolling rating by format and week-on-week movement.
WITH weekly AS (
    SELECT m.media_type,
           DATE_SUB(DATE(r.created_at), INTERVAL WEEKDAY(r.created_at) DAY) AS week_start,
           COUNT(r.rating) AS votes, SUM(r.rating) AS points
    FROM review r JOIN media m ON m.media_id = r.media_id
    WHERE r.status = 'Finished' AND r.rating IS NOT NULL
      AND r.created_at >= '2026-10-26' AND r.created_at < '2026-11-30'
    GROUP BY m.media_type, week_start
)
SELECT media_type, week_start, votes, ROUND(points / votes, 2) AS weekly_rating,
       ROUND(points / votes - LAG(points / votes) OVER (
           PARTITION BY media_type ORDER BY week_start
       ), 2) AS change_from_previous_week,
       ROUND(SUM(points) OVER trailing_weeks / SUM(votes) OVER trailing_weeks, 2) AS trailing_rating
FROM weekly
WINDOW trailing_weeks AS (
    PARTITION BY media_type ORDER BY week_start ROWS BETWEEN 3 PRECEDING AND CURRENT ROW
)
ORDER BY media_type, week_start;
