package com.mediary.review;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import com.mediary.testsupport.MediaryDatabaseTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@MediaryDatabaseTest
@AutoConfigureMockMvc
class ReviewDatabaseIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @MockitoSpyBean ReviewRepository repository;

    private final String owner = "review_a_" + UUID.randomUUID().toString().replace("-", "");
    private final String other = "review_b_" + UUID.randomUUID().toString().replace("-", "");
    private long mediaId;

    @BeforeEach
    void insertFixtures() {
        for (String name : new String[]{owner, other}) {
            jdbc.update("INSERT INTO app_user (username, email, password_hash) VALUES (?, ?, ?)",
                    name, name + "@example.test", "unused-test-hash");
        }
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(
                    "INSERT INTO media (title, media_type) VALUES (?, 'Movie')", Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, owner);
            return statement;
        }, key);
        mediaId = key.getKey().longValue();
        jdbc.update("INSERT INTO movie (media_id, duration_minutes, director) VALUES (?, 90, 'Test')", mediaId);
    }

    @AfterEach
    void removeFixtures() {
        if (mediaId > 0) {
            jdbc.update("DELETE FROM media WHERE media_id = ?", mediaId);
        }
        jdbc.update("DELETE FROM app_user WHERE username IN (?, ?)", owner, other);
    }

    @Test
    void maintainsAggregatesAndServesPublicAndPrivateViews() throws Exception {
        long first = create(owner, "Finished", "8", "Liked it");
        assertTotals(1, "8.00");
        long second = create(other, "Plan_to_Watch", "null", "");
        assertTotals(1, "8.00");

        mvc.perform(get("/api/media/{id}/reviews", mediaId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].review_id").value(first))
                .andExpect(jsonPath("$[0].username").value(owner))
                .andExpect(jsonPath("$[0].created_at").isString())
                .andExpect(jsonPath("$[0].email").doesNotHaveJsonPath())
                .andExpect(jsonPath("$[0].user_id").doesNotHaveJsonPath());
        mvc.perform(get("/api/library").param("status", "Plan_to_Watch").with(user(other)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].review_id").value(second))
                .andExpect(jsonPath("$[0].title").value(owner))
                .andExpect(jsonPath("$[0].media_type").value("Movie"));
        mvc.perform(get("/api/library").with(user(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].review_id").value(first));

        update(other, second, "10", 200);
        assertTotals(2, "9.00");
        update(owner, first, "6", 200);
        assertTotals(2, "8.00");
        update(owner, first, "null", 200);
        assertTotals(1, "10.00");
        mvc.perform(get("/api/media/{id}", mediaId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.average_rating").value(10.0))
                .andExpect(jsonPath("$.total_vote_count").value(1));
        mvc.perform(delete("/api/reviews/{id}", second).with(user(other)).with(csrf()))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        assertTotals(0, "0.00");
    }

    @Test
    void rejectsDuplicatesInvalidInputsAndCrossUserWrites() throws Exception {
        long id = create(owner, "Finished", "8", "Review");
        mvc.perform(post("/api/reviews").with(user(owner)).with(csrf()).contentType(APPLICATION_JSON)
                        .content(payload("Finished", "8", "Review")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("CONFLICT"));
        for (String invalid : new String[]{"0", "11", "8.5", "\"8\""}) {
            update(owner, id, invalid, 400);
        }
        update(other, id, "9", 403);
        mvc.perform(delete("/api/reviews/{id}", id).with(user(other)).with(csrf()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
        mvc.perform(get("/api/library").with(user(owner)).param("status", "Unknown"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/media/{id}/reviews", Long.MAX_VALUE)).andExpect(status().isNotFound());
        mvc.perform(post("/api/reviews").with(user(owner)).with(csrf()).contentType(APPLICATION_JSON)
                        .content("{\"media_id\":" + Long.MAX_VALUE + ",\"status\":\"Finished\"}"))
                .andExpect(status().isNotFound());
        assertTotals(1, "8.00");
    }

    @Test
    void rollsBackReviewAndAggregateWritesWhenTransactionFails() throws Exception {
        long id = create(owner, "Finished", "8", "Review");
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("Simulated failure after aggregate update");
        }).when(repository).refreshAggregates(mediaId);

        assertThrows(jakarta.servlet.ServletException.class, () -> update(owner, id, "10", 200));
        assertEquals(8, jdbc.queryForObject("SELECT rating FROM review WHERE review_id = ?", Integer.class, id));
        assertTotals(1, "8.00");
    }

    @Test
    void concurrentRatingsContributeToSameAggregate() throws Exception {
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> {
                start.await();
                return create(owner, "Finished", "8", "First");
            });
            var second = executor.submit(() -> {
                start.await();
                return create(other, "Finished", "10", "Second");
            });
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
            assertTotals(2, "9.00");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void roundsTheExactAverageOnceAtTheMediaScale() throws Exception {
        String prefix = owner + "r";
        try {
            jdbc.update("""
                    INSERT INTO app_user (username, email, password_hash)
                    WITH RECURSIVE numbers AS (
                        SELECT 1 AS n UNION ALL SELECT n + 1 FROM numbers WHERE n < 172
                    )
                    SELECT CONCAT(?, n), CONCAT(?, n, '@example.test'), 'unused-test-hash'
                    FROM numbers
                    """, prefix, prefix);
            jdbc.update("""
                    INSERT INTO review (user_id, media_id, rating, status)
                    SELECT user_id, ?, IF(CAST(SUBSTRING(username, ?) AS UNSIGNED) <= 32, 6, 5), 'Finished'
                    FROM app_user WHERE LEFT(username, ?) = ?
                    """, mediaId, prefix.length() + 1, prefix.length(), prefix);

            create(owner, "Finished", "5", "Rounding check");
            // 897 / 173 is just below 5.185 and rounds to 5.18.
            assertTotals(173, "5.18");
        } finally {
            jdbc.update("DELETE FROM app_user WHERE LEFT(username, ?) = ?", prefix.length(), prefix);
        }
    }

    private long create(String username, String statusValue, String rating, String text) throws Exception {
        String response = mvc.perform(post("/api/reviews").with(user(username)).with(csrf())
                        .contentType(APPLICATION_JSON).content(payload(statusValue, rating, text)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("review_id").asLong();
    }

    private String payload(String statusValue, String rating, String text) {
        // The spoofed user_id must be ignored in favor of the authenticated principal.
        return """
                {"media_id":%d,"status":"%s","rating":%s,"review_text":"%s","user_id":0}
                """.formatted(mediaId, statusValue, rating, text);
    }

    private void update(String username, long id, String rating, int expectedStatus) throws Exception {
        mvc.perform(put("/api/reviews/{id}", id).with(user(username)).with(csrf()).contentType(APPLICATION_JSON)
                        .content("{\"status\":\"Finished\",\"rating\":" + rating + "}"))
                .andExpect(status().is(expectedStatus));
    }

    private void assertTotals(int count, String average) {
        assertEquals(count, jdbc.queryForObject("SELECT total_vote_count FROM media WHERE media_id = ?", Integer.class, mediaId));
        assertEquals(new BigDecimal(average), jdbc.queryForObject("SELECT average_rating FROM media WHERE media_id = ?",
                BigDecimal.class, mediaId));
    }
}
