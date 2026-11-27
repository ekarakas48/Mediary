package com.mediary.customlist;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class CustomListRepository {

    private static final DateTimeFormatter ISO_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private final JdbcTemplate jdbc;

    public CustomListRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Map<String, Object>> findByUserId(long userId) {
        String sql = """
                SELECT
                    cl.list_id,
                    cl.list_name,
                    cl.description,
                    cl.created_at,
                    COUNT(li.media_id) AS item_count
                FROM custom_list cl
                LEFT JOIN list_item li ON li.list_id = cl.list_id
                WHERE cl.user_id = ?
                GROUP BY cl.list_id, cl.list_name, cl.description, cl.created_at
                ORDER BY cl.created_at DESC, cl.list_id DESC
                """;
        return jdbc.queryForList(sql, userId).stream()
                .map(this::formatListRow)
                .toList();
    }

    public Optional<Map<String, Object>> findById(long listId) {
        String sql = """
                SELECT
                    cl.list_id,
                    cl.list_name,
                    cl.description,
                    cl.created_at,
                    COUNT(li.media_id) AS item_count
                FROM custom_list cl
                LEFT JOIN list_item li ON li.list_id = cl.list_id
                WHERE cl.list_id = ?
                GROUP BY cl.list_id, cl.list_name, cl.description, cl.created_at
                """;
        List<Map<String, Object>> rows = jdbc.queryForList(sql, listId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(formatListRow(rows.get(0)));
    }

    public Optional<Long> findOwnerId(long listId) {
        List<Long> rows = jdbc.queryForList(
                "SELECT user_id FROM custom_list WHERE list_id = ?",
                Long.class,
                listId
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public long createList(long userId, String listName, String description) {
        String sql = "INSERT INTO custom_list (user_id, list_name, description) VALUES (?, ?, ?)";
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, userId);
            ps.setString(2, listName);
            if (description != null) {
                ps.setString(3, description);
            } else {
                ps.setNull(3, Types.LONGVARCHAR);
            }
            return ps;
        }, keyHolder);

        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("Failed to retrieve generated list_id");
        }
        return key.longValue();
    }

    public int updateList(long listId, String listName, String description) {
        return jdbc.update(
                "UPDATE custom_list SET list_name = ?, description = ? WHERE list_id = ?",
                listName, description, listId
        );
    }

    public int deleteList(long listId) {
        return jdbc.update("DELETE FROM custom_list WHERE list_id = ?", listId);
    }

    public boolean mediaExists(long mediaId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM media WHERE media_id = ?",
                Integer.class,
                mediaId
        );
        return count != null && count > 0;
    }

    public List<Map<String, Object>> findItemsByListId(long listId) {
        String sql = """
                SELECT
                    m.media_id,
                    m.title,
                    m.release_year,
                    m.genre,
                    m.media_type,
                    m.average_rating,
                    li.added_at
                FROM list_item li
                JOIN media m ON m.media_id = li.media_id
                WHERE li.list_id = ?
                ORDER BY li.added_at DESC, m.media_id ASC
                """;
        return jdbc.queryForList(sql, listId).stream()
                .map(this::formatItemRow)
                .toList();
    }

    public Optional<Map<String, Object>> findSingleItem(long listId, long mediaId) {
        String sql = """
                SELECT
                    li.list_id,
                    m.media_id,
                    m.title,
                    m.release_year,
                    m.genre,
                    m.media_type,
                    m.average_rating,
                    li.added_at
                FROM list_item li
                JOIN media m ON m.media_id = li.media_id
                WHERE li.list_id = ? AND li.media_id = ?
                """;
        List<Map<String, Object>> rows = jdbc.queryForList(sql, listId, mediaId);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> formatted = new LinkedHashMap<>();
        formatted.put("list_id", rows.get(0).get("list_id"));
        formatted.putAll(formatItemRow(rows.get(0)));
        return Optional.of(formatted);
    }

    public void addItem(long listId, long mediaId) {
        jdbc.update(
                "INSERT INTO list_item (list_id, media_id) VALUES (?, ?)",
                listId, mediaId
        );
    }

    public int removeItem(long listId, long mediaId) {
        return jdbc.update(
                "DELETE FROM list_item WHERE list_id = ? AND media_id = ?",
                listId, mediaId
        );
    }

    private Map<String, Object> formatListRow(Map<String, Object> row) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("list_id", row.get("list_id"));
        out.put("list_name", row.get("list_name"));
        out.put("description", row.get("description"));
        out.put("created_at", formatTimestamp(row.get("created_at")));
        out.put("item_count", row.get("item_count"));
        return out;
    }

    private Map<String, Object> formatItemRow(Map<String, Object> row) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("media_id", row.get("media_id"));
        out.put("title", row.get("title"));
        out.put("release_year", row.get("release_year"));
        out.put("genre", row.get("genre"));
        out.put("media_type", row.get("media_type"));
        out.put("average_rating", row.get("average_rating"));
        out.put("added_at", formatTimestamp(row.get("added_at")));
        return out;
    }

    private String formatTimestamp(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof LocalDateTime ldt) {
            return ldt.format(ISO_FORMATTER);
        }
        if (raw instanceof Timestamp ts) {
            return ts.toLocalDateTime().format(ISO_FORMATTER);
        }
        return String.valueOf(raw);
    }
}
