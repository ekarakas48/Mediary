-- Fixed fixture. Rerunning fills missing fixture rows and preserves existing pairs.
USE mediary_test_db;
SET @load_started = NOW(6);

-- The demo enables balanced names in this session. Evidence runs retain the original names.
CREATE TEMPORARY TABLE ece_numbers (
    n INT PRIMARY KEY, fixture_username VARCHAR(50) NOT NULL, fixture_title VARCHAR(255) NOT NULL
);
INSERT INTO ece_numbers (n, fixture_username, fixture_title)
WITH digits AS (
    SELECT 0 AS d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
    UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9
), numbers AS (
    SELECT a.d + b.d * 10 + c.d * 100 + e.d * 1000 AS n
    FROM digits a CROSS JOIN digits b CROSS JOIN digits c CROSS JOIN digits e
)
SELECT n,
       CONCAT(IF(@mediary_demo_balanced_names = 1 AND MOD(n, 2) = 1, 'idil_fixture_', 'ece_fixture_'), n),
       CONCAT(IF(@mediary_demo_balanced_names = 1 AND MOD(n, 2) = 1, 'IDIL', 'ECE'), ' Fixture Title ', n)
FROM numbers WHERE n < 2500;

CREATE TEMPORARY TABLE ece_users (n INT PRIMARY KEY, user_id BIGINT UNSIGNED NOT NULL UNIQUE);
CREATE TEMPORARY TABLE ece_media (n INT PRIMARY KEY, media_id BIGINT UNSIGNED NOT NULL UNIQUE,
                                  media_type ENUM('Movie','TV_Show','Book') NOT NULL);

START TRANSACTION;
INSERT INTO app_user (username, email, password_hash, registration_date)
SELECT n.fixture_username, CONCAT(n.fixture_username, '@example.test'),
       'disabled-synthetic-account',
       DATE_ADD('2024-01-01', INTERVAL MOD(CRC32(CONCAT('registered:', n.n)), 366) DAY)
FROM ece_numbers n
WHERE NOT EXISTS (
    SELECT 1 FROM app_user u WHERE u.username = n.fixture_username
       AND u.email = CONCAT(n.fixture_username, '@example.test')
);
SET @users_inserted = ROW_COUNT();

INSERT INTO media (title, release_year, genre, summary, media_type)
SELECT n.fixture_title, 1975 + MOD(n.n, 50),
       ELT(1 + MOD(FLOOR(n.n / 3), 5), 'Drama', 'Mystery', 'Fantasy', 'History', 'Comedy'),
       '[ECE_REVIEW_FIXTURE_V1]', ELT(1 + MOD(n.n, 3), 'Movie', 'TV_Show', 'Book')
FROM ece_numbers n
WHERE n.n < 1000
  AND NOT EXISTS (
      SELECT 1 FROM media m
      WHERE m.title = n.fixture_title AND m.summary = '[ECE_REVIEW_FIXTURE_V1]'
  );
SET @media_inserted = ROW_COUNT();

INSERT INTO ece_users
SELECT n.n, u.user_id
FROM ece_numbers n JOIN app_user u
  ON u.username = n.fixture_username
 AND u.email = CONCAT(n.fixture_username, '@example.test');

INSERT INTO ece_media
SELECT n.n, m.media_id, m.media_type
FROM ece_numbers n JOIN media m
  ON m.title = n.fixture_title AND m.summary = '[ECE_REVIEW_FIXTURE_V1]'
WHERE n.n < 1000;

INSERT INTO movie (media_id, duration_minutes, director)
SELECT e.media_id, 85 + MOD(e.n, 70), CONCAT('Fixture director ', MOD(e.n, 97))
FROM ece_media e LEFT JOIN movie d ON d.media_id = e.media_id
WHERE e.media_type = 'Movie' AND d.media_id IS NULL;
INSERT INTO tv_show (media_id, season_count, episode_count)
SELECT e.media_id, 1 + MOD(e.n, 7), 8 + MOD(e.n, 64)
FROM ece_media e LEFT JOIN tv_show d ON d.media_id = e.media_id
WHERE e.media_type = 'TV_Show' AND d.media_id IS NULL;
INSERT INTO book (media_id, page_count, author, publisher)
SELECT e.media_id, 100 + MOD(e.n, 550), CONCAT('Fixture author ', MOD(e.n, 97)), 'Fixture Press'
FROM ece_media e LEFT JOIN book d ON d.media_id = e.media_id
WHERE e.media_type = 'Book' AND d.media_id IS NULL;

-- 7 is coprime to 1000, so offsets 0..99 never repeat a title for one user.
-- The fixed date range and independent hashes keep comparisons repeatable.
SET @reviews_started = NOW(6);
INSERT INTO review (user_id, media_id, rating, review_text, status, created_at)
WITH pairs AS (
    SELECT u.user_id, m.media_id, m.media_type,
           CRC32(CONCAT('status:', u.n, ':', m.n)) AS status_seed,
           CRC32(CONCAT('rating:', u.n, ':', m.n)) AS rating_seed,
           CRC32(CONCAT('date:', u.n, ':', m.n)) AS date_seed
    FROM ece_users u
    CROSS JOIN ece_numbers n
    JOIN ece_media m ON m.n = MOD(u.n * 37 + n.n * 7, 1000)
    LEFT JOIN review r ON r.user_id = u.user_id AND r.media_id = m.media_id
    WHERE n.n < 100 AND r.review_id IS NULL
)
SELECT user_id, media_id,
       CASE WHEN MOD(status_seed, 10) < 8 AND MOD(rating_seed DIV 10, 5) <> 0
            THEN 1 + MOD(rating_seed, 10) END,
       CASE WHEN MOD(status_seed, 10) < 6 AND MOD(rating_seed DIV 50, 4) = 0
            THEN 'Synthetic review for repeatable analytics.' END,
       CASE WHEN MOD(status_seed, 10) < 6 THEN 'Finished'
            WHEN MOD(status_seed, 10) < 8 THEN 'In_Progress'
            WHEN media_type = 'Book' THEN 'Plan_to_Read' ELSE 'Plan_to_Watch' END,
       DATE_ADD('2025-01-01', INTERVAL MOD(date_seed, 700) DAY)
FROM pairs;
SET @reviews_inserted = ROW_COUNT();
SET @review_insert_ms = TIMESTAMPDIFF(MICROSECOND, @reviews_started, NOW(6)) / 1000;

UPDATE media m JOIN (
    SELECT e.media_id, COUNT(r.rating) AS votes, COALESCE(AVG(CAST(r.rating AS DECIMAL(14,12))), 0) AS average_score
    FROM ece_media e LEFT JOIN review r ON r.media_id = e.media_id
    GROUP BY e.media_id
) totals ON totals.media_id = m.media_id
SET m.total_vote_count = totals.votes, m.average_rating = CAST(totals.average_score AS DECIMAL(4,2))
WHERE m.total_vote_count <> totals.votes
   OR m.average_rating <> CAST(totals.average_score AS DECIMAL(4,2));
COMMIT;

SELECT @users_inserted AS users_inserted, @media_inserted AS media_inserted,
       @reviews_inserted AS reviews_inserted, @review_insert_ms AS review_insert_ms,
       TIMESTAMPDIFF(MICROSECOND, @load_started, NOW(6)) / 1000 AS total_load_ms;
