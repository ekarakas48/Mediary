package com.mediary.media;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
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
                SELECT m.media_id, m.title, m.release_year, m.genre, m.media_type, m.average_rating
                FROM media m
                WHERE 1 = 1
                """);
        List<Object> params = new ArrayList<>();

        if (criteria.query() != null) {
            sql.append(" AND m.title LIKE ?");
            params.add("%" + criteria.query() + "%");
        }
        if (criteria.mediaType() != null) {
            sql.append(" AND m.media_type = ?");
            params.add(criteria.mediaType());
        }
        if (criteria.genre() != null) {
            sql.append(" AND m.genre LIKE ?");
            params.add("%" + criteria.genre() + "%");
        }
        if (criteria.yearFrom() != null) {
            sql.append(" AND m.release_year >= ?");
            params.add(criteria.yearFrom());
        }
        if (criteria.yearTo() != null) {
            sql.append(" AND m.release_year <= ?");
            params.add(criteria.yearTo());
        }
        if (criteria.minRating() != null) {
            sql.append(" AND m.average_rating >= ?");
            params.add(criteria.minRating());
        }

        if (criteria.director() != null || criteria.minDuration() != null || criteria.maxDuration() != null) {
            sql.append(" AND EXISTS (SELECT 1 FROM movie mv WHERE mv.media_id = m.media_id");
            if (criteria.director() != null) {
                sql.append(" AND mv.director LIKE ?");
                params.add("%" + criteria.director() + "%");
            }
            if (criteria.minDuration() != null) {
                sql.append(" AND mv.duration_minutes >= ?");
                params.add(criteria.minDuration());
            }
            if (criteria.maxDuration() != null) {
                sql.append(" AND mv.duration_minutes <= ?");
                params.add(criteria.maxDuration());
            }
            sql.append(")");
        }

        if (criteria.minSeasons() != null) {
            sql.append(" AND EXISTS (SELECT 1 FROM tv_show tv WHERE tv.media_id = m.media_id AND tv.season_count >= ?)");
            params.add(criteria.minSeasons());
        }

        if (criteria.author() != null || criteria.publisher() != null
                || criteria.minPages() != null || criteria.maxPages() != null) {
            sql.append(" AND EXISTS (SELECT 1 FROM book b WHERE b.media_id = m.media_id");
            if (criteria.author() != null) {
                sql.append(" AND b.author LIKE ?");
                params.add("%" + criteria.author() + "%");
            }
            if (criteria.publisher() != null) {
                sql.append(" AND b.publisher LIKE ?");
                params.add("%" + criteria.publisher() + "%");
            }
            if (criteria.minPages() != null) {
                sql.append(" AND b.page_count >= ?");
                params.add(criteria.minPages());
            }
            if (criteria.maxPages() != null) {
                sql.append(" AND b.page_count <= ?");
                params.add(criteria.maxPages());
            }
            sql.append(")");
        }

        // Order by clause comes strictly from the MediaSort allowlist enum.
        sql.append(" ORDER BY ").append(criteria.sort().getOrderByClause());
        sql.append(" LIMIT ?");
        params.add(criteria.limit());

        return jdbc.queryForList(sql.toString(), params.toArray());
    }

    public Map<String, Object> findFilterOptions(String mediaType) {
        Map<String, Object> options = new LinkedHashMap<>();

        List<String> genres = mediaType == null
                ? jdbc.queryForList(
                        "SELECT DISTINCT genre FROM media WHERE genre IS NOT NULL AND genre <> '' ORDER BY genre ASC",
                        String.class)
                : jdbc.queryForList(
                        "SELECT DISTINCT genre FROM media WHERE media_type = ? AND genre IS NOT NULL AND genre <> '' ORDER BY genre ASC",
                        String.class,
                        mediaType);

        List<Integer> years = mediaType == null
                ? jdbc.queryForList(
                        "SELECT DISTINCT release_year FROM media WHERE release_year IS NOT NULL ORDER BY release_year DESC",
                        Integer.class)
                : jdbc.queryForList(
                        "SELECT DISTINCT release_year FROM media WHERE media_type = ? AND release_year IS NOT NULL ORDER BY release_year DESC",
                        Integer.class,
                        mediaType);

        options.put("genres", genres);
        options.put("years", years);

        if (mediaType == null || "Movie".equals(mediaType)) {
            List<String> directors = jdbc.queryForList(
                    "SELECT DISTINCT director FROM movie WHERE director IS NOT NULL AND director <> '' ORDER BY director ASC",
                    String.class);
            options.put("directors", directors);
        } else {
            options.put("directors", List.of());
        }

        if (mediaType == null || "Book".equals(mediaType)) {
            List<String> authors = jdbc.queryForList(
                    "SELECT DISTINCT author FROM book WHERE author IS NOT NULL AND author <> '' ORDER BY author ASC",
                    String.class);
            List<String> publishers = jdbc.queryForList(
                    "SELECT DISTINCT publisher FROM book WHERE publisher IS NOT NULL AND publisher <> '' ORDER BY publisher ASC",
                    String.class);
            options.put("authors", authors);
            options.put("publishers", publishers);
        } else {
            options.put("authors", List.of());
            options.put("publishers", List.of());
        }

        return options;
    }
}
