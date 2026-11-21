package com.mediary.media;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/media")
public class MediaController {
    private final JdbcTemplate jdbc;
    public MediaController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(defaultValue = "") String q) {
        return jdbc.queryForList("""
            SELECT media_id, title, release_year, genre, media_type, average_rating
            FROM media
            WHERE title LIKE ?
            ORDER BY title
            LIMIT 50
            """, "%" + q + "%");
    }
}
