USE mediary_test_db;

DELIMITER //
CREATE PROCEDURE ece_review_transaction_proof()
BEGIN
    DECLARE probe_user BIGINT UNSIGNED;
    DECLARE probe_media BIGINT UNSIGNED;
    DECLARE locked_media BIGINT UNSIGNED;
    DECLARE before_count, actual_count INT;
    DECLARE before_average, actual_average, committed_average DECIMAL(4,2);
    DECLARE actual_rating INT;
    DECLARE duplicate_error, fk_error INT DEFAULT 0;
    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        ROLLBACK;
        RESIGNAL;
    END;

    SELECT media_id INTO probe_media FROM media
    WHERE title = 'ECE Fixture Title 0' AND summary = '[ECE_REVIEW_FIXTURE_V1]';
    IF probe_media IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Load the Ece fixture before running the proof';
    END IF;

    START TRANSACTION;
    SELECT media_id, total_vote_count, average_rating INTO locked_media, before_count, before_average
    FROM media WHERE media_id = probe_media FOR UPDATE;
    INSERT INTO app_user (username, email, password_hash)
    VALUES ('ece_transaction_probe', 'ece_transaction_probe@example.test', 'disabled-synthetic-account');
    SET probe_user = LAST_INSERT_ID();
    INSERT INTO review (user_id, media_id, status, rating)
    VALUES (probe_user, probe_media, 'Finished', 8);
    SELECT COUNT(rating), COALESCE(AVG(CAST(rating AS DECIMAL(14,12))), 0) INTO actual_count, actual_average
    FROM review WHERE media_id = probe_media;
    UPDATE media SET total_vote_count = actual_count, average_rating = actual_average
    WHERE media_id = probe_media;
    SET committed_average = actual_average;
    COMMIT;

    SELECT r.rating, m.total_vote_count, m.average_rating INTO actual_rating, actual_count, actual_average
    FROM review r JOIN media m ON m.media_id = r.media_id
    WHERE r.media_id = probe_media AND r.user_id = probe_user;
    IF NOT (actual_rating <=> 8) OR NOT (actual_count <=> before_count + 1)
        OR NOT (actual_average <=> committed_average) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'COMMIT check failed';
    END IF;
    SELECT 'COMMIT' AS evidence, before_count AS votes_before,
           actual_count AS votes_after, actual_rating AS committed_rating, actual_average AS stored_average;

    START TRANSACTION;
    SELECT media_id INTO locked_media FROM media WHERE media_id = probe_media FOR UPDATE;
    UPDATE review SET rating = NULL WHERE user_id = probe_user AND media_id = probe_media;
    SELECT COUNT(rating), COALESCE(AVG(CAST(rating AS DECIMAL(14,12))), 0) INTO actual_count, actual_average
    FROM review WHERE media_id = probe_media;
    UPDATE media SET total_vote_count = actual_count, average_rating = actual_average
    WHERE media_id = probe_media;
    SELECT 'IN TRANSACTION' AS evidence, actual_count AS votes_after_clearing, actual_average AS pending_average;
    ROLLBACK;

    SELECT r.rating, m.total_vote_count, m.average_rating INTO actual_rating, actual_count, actual_average
    FROM review r JOIN media m ON m.media_id = r.media_id
    WHERE r.media_id = probe_media AND r.user_id = probe_user;
    IF NOT (actual_rating <=> 8) OR NOT (actual_count <=> before_count + 1)
        OR NOT (actual_average <=> committed_average) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'ROLLBACK check failed';
    END IF;
    SELECT 'ROLLBACK' AS evidence, actual_rating AS restored_rating,
           actual_count AS restored_votes, actual_average AS restored_average;

    START TRANSACTION;
    BEGIN
        DECLARE CONTINUE HANDLER FOR 1062 SET duplicate_error = 1062;
        INSERT INTO review (user_id, media_id, status, rating)
        VALUES (probe_user, probe_media, 'Finished', 9);
    END;
    BEGIN
        DECLARE CONTINUE HANDLER FOR 1452 SET fk_error = 1452;
        INSERT INTO review (user_id, media_id, status, rating)
        VALUES (probe_user, 18446744073709551615, 'Finished', 7);
    END;
    ROLLBACK;
    IF duplicate_error <> 1062 OR fk_error <> 1452 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Expected UNIQUE or FK constraint error did not occur';
    END IF;
    SELECT 'REJECTED' AS evidence, duplicate_error AS unique_errno, fk_error AS fk_errno;

    -- Delete only the probe, then restore the media aggregate in the same transaction.
    START TRANSACTION;
    SELECT media_id INTO locked_media FROM media WHERE media_id = probe_media FOR UPDATE;
    DELETE FROM review WHERE user_id = probe_user AND media_id = probe_media;
    DELETE FROM app_user WHERE user_id = probe_user;
    SELECT COUNT(rating), COALESCE(AVG(CAST(rating AS DECIMAL(14,12))), 0) INTO actual_count, actual_average
    FROM review WHERE media_id = probe_media;
    UPDATE media SET total_vote_count = actual_count, average_rating = actual_average
    WHERE media_id = probe_media;
    IF NOT (actual_count <=> before_count) OR NOT (actual_average <=> before_average) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Cleanup aggregate differs from baseline';
    END IF;
    COMMIT;
    SELECT 'RESTORED' AS evidence, actual_count AS votes, actual_average AS average_rating;
END//
DELIMITER ;

CALL ece_review_transaction_proof();
DROP PROCEDURE ece_review_transaction_proof;
