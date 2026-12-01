-- Book completion by registration cohort among users who also finish screen titles.
SELECT YEAR(u.registration_date) AS registration_year,
       QUARTER(u.registration_date) AS registration_quarter,
       COUNT(DISTINCT u.user_id) AS cross_format_readers,
       COUNT(*) AS book_entries,
       SUM(r.status = 'Finished') AS books_finished,
       ROUND(100 * SUM(r.status = 'Finished') / COUNT(*), 2) AS completion_pct
FROM review r JOIN app_user u ON u.user_id = r.user_id
JOIN media m ON m.media_id = r.media_id
WHERE m.media_type = 'Book'
  AND EXISTS (
      SELECT 1 FROM review screen JOIN media title ON title.media_id = screen.media_id
      WHERE screen.user_id = r.user_id AND screen.status = 'Finished'
        AND title.media_type IN ('Movie', 'TV_Show')
  )
GROUP BY YEAR(u.registration_date), QUARTER(u.registration_date)
HAVING COUNT(DISTINCT u.user_id) >= 30
ORDER BY registration_year, registration_quarter;
