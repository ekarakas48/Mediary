USE mediary_test_db;

-- Independent validation of the entire isolated dataset.
WITH recomputed AS (
    SELECT media_id, COUNT(rating) AS votes, CAST(SUM(CAST(rating AS DECIMAL(14,12))) / NULLIF(COUNT(rating), 0) AS DECIMAL(4,2)) AS average_score
    FROM review GROUP BY media_id
)
SELECT
    COUNT(*) AS reviews,
    COUNT(r.rating) AS rated_reviews,
    COUNT(*) - COUNT(r.rating) AS unrated_reviews,
    COUNT(DISTINCT r.user_id) AS reviewing_users,
    COUNT(DISTINCT r.media_id) AS reviewed_titles,
    COUNT(*) - COUNT(DISTINCT r.user_id, r.media_id) AS duplicate_pairs,
    SUM(u.user_id IS NULL OR m.media_id IS NULL) AS orphan_reviews,
    SUM(r.rating IS NOT NULL AND r.rating NOT BETWEEN 1 AND 10) AS invalid_ratings,
    SUM((r.status = 'Plan_to_Read' AND m.media_type <> 'Book') OR
        (r.status = 'Plan_to_Watch' AND m.media_type = 'Book')) AS invalid_status_type,
    SUM(r.rating) AS rating_points,
    (SELECT COUNT(*) FROM media mm LEFT JOIN recomputed a ON a.media_id = mm.media_id
     WHERE mm.total_vote_count <> COALESCE(a.votes, 0)
        OR mm.average_rating <> COALESCE(a.average_score, 0)) AS aggregate_mismatches
FROM review r LEFT JOIN app_user u ON u.user_id = r.user_id
LEFT JOIN media m ON m.media_id = r.media_id;
