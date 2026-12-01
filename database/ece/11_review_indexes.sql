USE mediary_test_db;

-- Date range and covering columns for recent completion and trend analytics.
CREATE INDEX idx_review_status_date_media_user_rating
    ON review (status, created_at, media_id, user_id, rating);
-- User-scoped, finished-entry lookup for the cross-format cohort query.
CREATE INDEX idx_review_user_status_media
    ON review (user_id, status, media_id);
