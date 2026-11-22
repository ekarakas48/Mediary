package com.mediary.media;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Repository
public class MediaRepository {
    private final JdbcTemplate jdbc;

    public MediaRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Map<String, Object>> search(MediaSearchCriteria criteria) {
        StringBuilder sql = new StringBuilder("""
                SELECT media_id, title, release_year, genre, media_type, average_rating
                FROM media
                WHERE 1 = 1
                """);
        List<Object> params = new ArrayList<>();

        if (criteria.query() != null) {
            sql.append(" AND title LIKE ?");
            params.add("%" + criteria.query() + "%");
        }
        if (criteria.mediaType() != null) {
            sql.append(" AND media_type = ?");
            params.add(criteria.mediaType());
        }
        if (criteria.genre() != null) {
            sql.append(" AND genre LIKE ?");
            params.add("%" + criteria.genre() + "%");
        }
        if (criteria.yearFrom() != null) {
            sql.append(" AND release_year >= ?");
            params.add(criteria.yearFrom());
        }
        if (criteria.yearTo() != null) {
            sql.append(" AND release_year <= ?");
            params.add(criteria.yearTo());
        }
        if (criteria.minRating() != null) {
            sql.append(" AND average_rating >= ?");
            params.add(criteria.minRating());
        }

        // Order by clause comes strictly from the MediaSort allowlist enum.
        sql.append(" ORDER BY ").append(criteria.sort().getOrderByClause());
        sql.append(" LIMIT ?");
        params.add(criteria.limit());

        return jdbc.queryForList(sql.toString(), params.toArray());
    }
}
