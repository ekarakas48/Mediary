package com.mediary.admin;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Types;
import java.util.List;
import java.util.Optional;

@Repository
public class AdminMediaRepository {

    private final JdbcTemplate jdbc;

    public AdminMediaRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insertMedia(String title, Integer releaseYear, String genre, String summary, String mediaType) {
        String sql = """
                INSERT INTO media (title, release_year, genre, summary, media_type)
                VALUES (?, ?, ?, ?, ?)
                """;
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, title);
            if (releaseYear != null) {
                ps.setInt(2, releaseYear);
            } else {
                ps.setNull(2, Types.SMALLINT);
            }
            if (genre != null) {
                ps.setString(3, genre);
            } else {
                ps.setNull(3, Types.VARCHAR);
            }
            if (summary != null) {
                ps.setString(4, summary);
            } else {
                ps.setNull(4, Types.LONGVARCHAR);
            }
            ps.setString(5, mediaType);
            return ps;
        }, keyHolder);

        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("Failed to retrieve generated media_id");
        }
        return key.longValue();
    }

    public void insertMovie(long mediaId, int durationMinutes, String director) {
        jdbc.update(
                "INSERT INTO movie (media_id, duration_minutes, director) VALUES (?, ?, ?)",
                mediaId, durationMinutes, director
        );
    }

    public void insertTvShow(long mediaId, int seasonCount, int episodeCount) {
        jdbc.update(
                "INSERT INTO tv_show (media_id, season_count, episode_count) VALUES (?, ?, ?)",
                mediaId, seasonCount, episodeCount
        );
    }

    public void insertBook(long mediaId, int pageCount, String author, String publisher) {
        jdbc.update(
                "INSERT INTO book (media_id, page_count, author, publisher) VALUES (?, ?, ?, ?)",
                mediaId, pageCount, author, publisher
        );
    }

    public Optional<String> findMediaTypeById(long mediaId) {
        List<String> rows = jdbc.queryForList(
                "SELECT media_type FROM media WHERE media_id = ?",
                String.class,
                mediaId
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public int updateMedia(long mediaId, String title, Integer releaseYear, String genre, String summary) {
        return jdbc.update(
                """
                UPDATE media
                SET title = ?, release_year = ?, genre = ?, summary = ?
                WHERE media_id = ?
                """,
                title, releaseYear, genre, summary, mediaId
        );
    }

    public int updateMovie(long mediaId, int durationMinutes, String director) {
        return jdbc.update(
                "UPDATE movie SET duration_minutes = ?, director = ? WHERE media_id = ?",
                durationMinutes, director, mediaId
        );
    }

    public int updateTvShow(long mediaId, int seasonCount, int episodeCount) {
        return jdbc.update(
                "UPDATE tv_show SET season_count = ?, episode_count = ? WHERE media_id = ?",
                seasonCount, episodeCount, mediaId
        );
    }

    public int updateBook(long mediaId, int pageCount, String author, String publisher) {
        return jdbc.update(
                "UPDATE book SET page_count = ?, author = ?, publisher = ? WHERE media_id = ?",
                pageCount, author, publisher, mediaId
        );
    }

    public int deleteMedia(long mediaId) {
        return jdbc.update("DELETE FROM media WHERE media_id = ?", mediaId);
    }
}
