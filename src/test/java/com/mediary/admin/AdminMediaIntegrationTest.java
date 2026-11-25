package com.mediary.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class AdminMediaIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoSpyBean
    private AdminMediaRepository adminMediaRepository;

    private static final String SAMPLE_MOVIE_JSON = """
            {
              "title": "Test Interstellar AdminCRUD",
              "release_year": 2014,
              "genre": "Sci-Fi",
              "summary": "Explorers travel through a wormhole.",
              "media_type": "Movie",
              "details": {
                "duration_minutes": 169,
                "director": "Christopher Nolan"
              }
            }
            """;

    @Test
    void shouldRejectGuestWith401OnAdminPost() throws Exception {
        mockMvc.perform(post("/api/admin/media")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SAMPLE_MOVIE_JSON))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
    }

    @Test
    void shouldRejectStandardUserWith403AndLeaveDatabaseUnchanged() throws Exception {
        Integer before = jdbc.queryForObject("SELECT COUNT(*) FROM media", Integer.class);

        mockMvc.perform(post("/api/admin/media")
                        .with(user("stduser").roles("STANDARD"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SAMPLE_MOVIE_JSON))
                .andExpect(status().isForbidden());

        Integer after = jdbc.queryForObject("SELECT COUNT(*) FROM media", Integer.class);
        assertEquals(before, after);
    }

    @Test
    void shouldRejectStandardUserOnAdminPageAndAllowAdmin() throws Exception {
        mockMvc.perform(get("/admin/media").with(user("stduser").roles("STANDARD")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/admin/media").with(user("adminuser").roles("ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    void shouldCreateUpdateBlockTypeChangeAndCascadeDeleteMovie() throws Exception {
        Long createdId = null;
        try {
            MvcResult createRes = mockMvc.perform(post("/api/admin/media")
                            .with(user("adminuser").roles("ADMIN"))
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(SAMPLE_MOVIE_JSON))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.media_id").isNumber())
                    .andExpect(jsonPath("$.title").value("Test Interstellar AdminCRUD"))
                    .andExpect(jsonPath("$.details.duration_minutes").value(169))
                    .andExpect(jsonPath("$.details.director").value("Christopher Nolan"))
                    .andReturn();

            JsonNode createdJson = objectMapper.readTree(createRes.getResponse().getContentAsString());
            createdId = createdJson.get("media_id").asLong();

            Integer movieRows = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM movie WHERE media_id = ?", Integer.class, createdId);
            assertEquals(1, movieRows);

            // Update Movie successfully
            String updateJson = """
                    {
                      "title": "Test Interstellar Updated",
                      "release_year": 2014,
                      "genre": "Sci-Fi",
                      "summary": "Updated synopsis.",
                      "media_type": "Movie",
                      "details": {
                        "duration_minutes": 170,
                        "director": "C. Nolan"
                      }
                    }
                    """;
            mockMvc.perform(put("/api/admin/media/" + createdId)
                            .with(user("adminuser").roles("ADMIN"))
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(updateJson))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.title").value("Test Interstellar Updated"))
                    .andExpect(jsonPath("$.details.duration_minutes").value(170))
                    .andExpect(jsonPath("$.details.director").value("C. Nolan"));

            // Disallow media_type change (Movie -> Book) with 400
            String typeChangeJson = """
                    {
                      "title": "Test Interstellar Updated",
                      "release_year": 2014,
                      "genre": "Sci-Fi",
                      "summary": "Updated synopsis.",
                      "media_type": "Book",
                      "details": {
                        "page_count": 300,
                        "author": "Author"
                      }
                    }
                    """;
            mockMvc.perform(put("/api/admin/media/" + createdId)
                            .with(user("adminuser").roles("ADMIN"))
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(typeChangeJson))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("VALIDATION_ERROR"));

            // Delete and verify ON DELETE CASCADE removes subtype row too
            mockMvc.perform(delete("/api/admin/media/" + createdId)
                            .with(user("adminuser").roles("ADMIN"))
                            .with(csrf()))
                    .andExpect(status().isNoContent());

            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM media WHERE media_id = ?", Integer.class, createdId));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM movie WHERE media_id = ?", Integer.class, createdId));
            createdId = null;
        } finally {
            if (createdId != null) {
                jdbc.update("DELETE FROM media WHERE media_id = ?", createdId);
            }
        }
    }

    @Test
    void shouldCreateAndCascadeDeleteTvShowAndBookSubtypes() throws Exception {
        Long tvId = null;
        Long bookId = null;
        try {
            String tvJson = """
                    {
                      "title": "Test Dark AdminCRUD",
                      "release_year": 2017,
                      "genre": "Sci-Fi",
                      "summary": "German mystery series",
                      "media_type": "TV_Show",
                      "details": { "season_count": 3, "episode_count": 26 }
                    }
                    """;
            MvcResult tvRes = mockMvc.perform(post("/api/admin/media")
                            .with(user("adminuser").roles("ADMIN"))
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(tvJson))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.details.season_count").value(3))
                    .andExpect(jsonPath("$.details.episode_count").value(26))
                    .andReturn();
            tvId = objectMapper.readTree(tvRes.getResponse().getContentAsString()).get("media_id").asLong();
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM tv_show WHERE media_id = ?", Integer.class, tvId));

            String bookJson = """
                    {
                      "title": "Test Neuromancer AdminCRUD",
                      "release_year": 1984,
                      "genre": "Cyberpunk",
                      "summary": "Classic sci-fi novel",
                      "media_type": "Book",
                      "details": { "page_count": 271, "author": "William Gibson", "publisher": "Ace" }
                    }
                    """;
            MvcResult bookRes = mockMvc.perform(post("/api/admin/media")
                            .with(user("adminuser").roles("ADMIN"))
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(bookJson))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.details.page_count").value(271))
                    .andExpect(jsonPath("$.details.author").value("William Gibson"))
                    .andExpect(jsonPath("$.details.publisher").value("Ace"))
                    .andReturn();
            bookId = objectMapper.readTree(bookRes.getResponse().getContentAsString()).get("media_id").asLong();
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM book WHERE media_id = ?", Integer.class, bookId));

            mockMvc.perform(delete("/api/admin/media/" + tvId).with(user("adminuser").roles("ADMIN")).with(csrf()))
                    .andExpect(status().isNoContent());
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM tv_show WHERE media_id = ?", Integer.class, tvId));
            tvId = null;

            mockMvc.perform(delete("/api/admin/media/" + bookId).with(user("adminuser").roles("ADMIN")).with(csrf()))
                    .andExpect(status().isNoContent());
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM book WHERE media_id = ?", Integer.class, bookId));
            bookId = null;
        } finally {
            if (tvId != null) jdbc.update("DELETE FROM media WHERE media_id = ?", tvId);
            if (bookId != null) jdbc.update("DELETE FROM media WHERE media_id = ?", bookId);
        }
    }

    @Test
    void shouldRollbackMediaInsertWhenSubtypeInsertFailsLeavingNoOrphanRow() throws Exception {
        String rollbackTitle = "Rollback Proof Orphan Check";
        try {
            doThrow(new RuntimeException("Simulated subtype DB failure"))
                    .when(adminMediaRepository)
                    .insertMovie(anyLong(), anyInt(), anyString());

            String payload = """
                    {
                      "title": "Rollback Proof Orphan Check",
                      "release_year": 2025,
                      "genre": "Thriller",
                      "summary": "Should roll back completely",
                      "media_type": "Movie",
                      "details": { "duration_minutes": 115, "director": "Test Director" }
                    }
                    """;

            assertThrows(Exception.class, () ->
                    mockMvc.perform(post("/api/admin/media")
                            .with(user("adminuser").roles("ADMIN"))
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
            );

            Integer orphanCount = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM media WHERE title = ?", Integer.class, rollbackTitle);
            assertEquals(0, orphanCount, "Transaction rollback must leave zero orphan rows in media table");
        } finally {
            reset(adminMediaRepository);
            jdbc.update("DELETE FROM media WHERE title = ?", rollbackTitle);
        }
    }
}
