package com.mediary.review;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;
import java.sql.Types;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class ReviewRepository {
    private final JdbcTemplate jdbc;

    public ReviewRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<String> lockMedia(long mediaId) {
        return jdbc.query("SELECT media_type FROM media WHERE media_id = ? FOR UPDATE",
                (rs, row) -> rs.getString("media_type"), mediaId).stream().findFirst();
    }

    boolean mediaExists(long mediaId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM media WHERE media_id = ?)", Boolean.class, mediaId));
    }

    record ReviewIdentity(long mediaId, long userId) {}

    Optional<ReviewIdentity> findIdentity(long reviewId, boolean lock) {
        String sql = "SELECT media_id, user_id FROM review WHERE review_id = ?";
        return jdbc.query(lock ? sql + " FOR UPDATE" : sql,
                (rs, row) -> new ReviewIdentity(rs.getLong("media_id"), rs.getLong("user_id")),
                reviewId).stream().findFirst();
    }

    long insert(long userId, long mediaId, String status, Integer rating, String text) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO review (user_id, media_id, status, rating, review_text)
                    VALUES (?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, userId);
            statement.setLong(2, mediaId);
            statement.setString(3, status);
            statement.setObject(4, rating, Types.TINYINT);
            statement.setString(5, text);
            return statement;
        }, key);
        Number id = key.getKey();
        if (id == null) {
            throw new IllegalStateException("Review insert did not return a generated ID");
        }
        return id.longValue();
    }

    void update(long reviewId, long userId, String status, Integer rating, String text) {
        jdbc.update("""
                UPDATE review SET status = ?, rating = ?, review_text = ?
                WHERE review_id = ? AND user_id = ?
                """, status, rating, text, reviewId, userId);
    }

    void delete(long reviewId, long userId) {
        jdbc.update("DELETE FROM review WHERE review_id = ? AND user_id = ?", reviewId, userId);
    }

    public void refreshAggregates(long mediaId) {
        // Keep precision until the stored two-decimal value is rounded.
        var totals = jdbc.queryForObject("""
                SELECT COUNT(rating) AS vote_count,
                       CAST(COALESCE(AVG(CAST(rating AS DECIMAL(14,12))), 0) AS DECIMAL(4,2)) AS average_rating
                FROM review WHERE media_id = ?
                """, (rs, row) -> new RatingTotals(rs.getLong("vote_count"), rs.getBigDecimal("average_rating")), mediaId);
        jdbc.update("UPDATE media SET total_vote_count = ?, average_rating = ? WHERE media_id = ?",
                totals.count(), totals.average(), mediaId);
    }

    private record RatingTotals(long count, java.math.BigDecimal average) {}

    Map<String, Object> findRecord(long reviewId) {
        return jdbc.queryForMap("""
                SELECT review_id, user_id, media_id, status, rating, review_text,
                       DATE_FORMAT(created_at, '%Y-%m-%dT%H:%i:%s') AS created_at
                FROM review WHERE review_id = ?
                """, reviewId);
    }

    List<Map<String, Object>> findPublicReviews(long mediaId) {
        // A public review is a nonblank written comment on a finished or in-progress item.
        // Rating-only interactions still contribute to the media aggregate.
        return jdbc.queryForList("""
                SELECT r.review_id, u.username, r.rating, r.review_text,
                       DATE_FORMAT(r.created_at, '%Y-%m-%dT%H:%i:%s') AS created_at
                FROM review r JOIN app_user u ON u.user_id = r.user_id
                WHERE r.media_id = ? AND r.status IN ('Finished', 'In_Progress')
                  AND r.review_text REGEXP '[^[:space:]]'
                ORDER BY r.created_at DESC, r.review_id DESC
                """, mediaId);
    }

    List<Map<String, Object>> findLibrary(long userId, String status) {
        String sql = """
                SELECT r.review_id, r.media_id, m.title, m.media_type, r.status, r.rating, r.review_text
                FROM review r JOIN media m ON m.media_id = r.media_id
                WHERE r.user_id = ?
                """;
        String order = " ORDER BY r.created_at DESC, r.review_id DESC";
        return status == null ? jdbc.queryForList(sql + order, userId)
                : jdbc.queryForList(sql + " AND r.status = ?" + order, userId, status);
    }
}
