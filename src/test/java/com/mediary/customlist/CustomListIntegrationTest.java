package com.mediary.customlist;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.PreparedStatement;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class CustomListIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    private long insertTestUser(String username, String email) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(conn -> {
            PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO app_user (username, email, password_hash, role) VALUES (?, ?, ?, 'Standard')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, username);
            ps.setString(2, email);
            ps.setString(3, "$2a$10$dummyhashfortestingonly000000000000000000000000000000");
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    @Test
    void shouldRejectGuestWith401OnListsEndpoints() throws Exception {
        mockMvc.perform(get("/api/lists"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));

        mockMvc.perform(post("/api/lists")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"list_name\":\"Guest List\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldSupportFullCrudAllThreeMediaTypesDuplicate409CrossUser403AndCascadeDelete() throws Exception {
        String userA = "list_owner_test_" + System.nanoTime();
        String userB = "list_other_test_" + System.nanoTime();
        Long userAId = null;
        Long userBId = null;
        Long listId = null;

        try {
            userAId = insertTestUser(userA, userA + "@example.com");
            userBId = insertTestUser(userB, userB + "@example.com");

            // 1. User A creates a list
            MvcResult createRes = mockMvc.perform(post("/api/lists")
                            .with(user(userA).roles("STANDARD"))
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"list_name\":\"2026 Favorites\",\"description\":\"Movie + TV + Book picks\"}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.list_id").isNumber())
                    .andExpect(jsonPath("$.list_name").value("2026 Favorites"))
                    .andExpect(jsonPath("$.description").value("Movie + TV + Book picks"))
                    .andReturn();

            JsonNode createdJson = objectMapper.readTree(createRes.getResponse().getContentAsString());
            listId = createdJson.get("list_id").asLong();

            // 2. User A sees own list; User B sees empty list
            mockMvc.perform(get("/api/lists").with(user(userA).roles("STANDARD")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].list_id").value(listId));

            mockMvc.perform(get("/api/lists").with(user(userB).roles("STANDARD")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(0));

            // 3. User A updates list name & description
            mockMvc.perform(put("/api/lists/" + listId)
                            .with(user(userA).roles("STANDARD"))
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"list_name\":\"All-Time Favorites\",\"description\":\"Updated description\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.list_name").value("All-Time Favorites"))
                    .andExpect(jsonPath("$.description").value("Updated description"));

            // 4. User A adds Movie (1), TV_Show (2), and Book (3)
            for (int mediaId : new int[]{1, 2, 3}) {
                mockMvc.perform(post("/api/lists/" + listId + "/items")
                                .with(user(userA).roles("STANDARD"))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"media_id\":" + mediaId + "}"))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.media_id").value(mediaId));
            }

            // 5. Verify all 3 items returned
            mockMvc.perform(get("/api/lists/" + listId + "/items").with(user(userA).roles("STANDARD")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(3));

            // 6. Duplicate media item -> 409 Conflict, still 1 row for (listId, 1)
            mockMvc.perform(post("/api/lists/" + listId + "/items")
                            .with(user(userA).roles("STANDARD"))
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"media_id\":1}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("CONFLICT"));

            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM list_item WHERE list_id = ? AND media_id = 1", Integer.class, listId));

            // 7. Non-existent media_id (FK check) -> 404 Not Found
            mockMvc.perform(post("/api/lists/" + listId + "/items")
                            .with(user(userA).roles("STANDARD"))
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"media_id\":999999}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error").value("NOT_FOUND"));

            // 8. Cross-account access: User B blocked with 403 on every operation
            mockMvc.perform(get("/api/lists/" + listId + "/items").with(user(userB).roles("STANDARD")))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("FORBIDDEN"));

            mockMvc.perform(put("/api/lists/" + listId)
                            .with(user(userB).roles("STANDARD"))
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"list_name\":\"Stolen\"}"))
                    .andExpect(status().isForbidden());

            mockMvc.perform(post("/api/lists/" + listId + "/items")
                            .with(user(userB).roles("STANDARD"))
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"media_id\":1}"))
                    .andExpect(status().isForbidden());

            mockMvc.perform(delete("/api/lists/" + listId + "/items/1")
                            .with(user(userB).roles("STANDARD"))
                            .with(csrf()))
                    .andExpect(status().isForbidden());

            mockMvc.perform(delete("/api/lists/" + listId)
                            .with(user(userB).roles("STANDARD"))
                            .with(csrf()))
                    .andExpect(status().isForbidden());

            // Verify User A's 3 items are completely untouched
            assertEquals(3, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM list_item WHERE list_id = ?", Integer.class, listId));

            // 9. User A removes one item (204)
            mockMvc.perform(delete("/api/lists/" + listId + "/items/2")
                            .with(user(userA).roles("STANDARD"))
                            .with(csrf()))
                    .andExpect(status().isNoContent());

            assertEquals(2, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM list_item WHERE list_id = ?", Integer.class, listId));

            // 10. User A deletes entire list -> ON DELETE CASCADE removes remaining list_item rows
            mockMvc.perform(delete("/api/lists/" + listId)
                            .with(user(userA).roles("STANDARD"))
                            .with(csrf()))
                    .andExpect(status().isNoContent());

            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM custom_list WHERE list_id = ?", Integer.class, listId));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM list_item WHERE list_id = ?", Integer.class, listId));
            listId = null;
        } finally {
            if (listId != null) jdbc.update("DELETE FROM custom_list WHERE list_id = ?", listId);
            if (userAId != null) jdbc.update("DELETE FROM app_user WHERE user_id = ?", userAId);
            if (userBId != null) jdbc.update("DELETE FROM app_user WHERE user_id = ?", userBId);
        }
    }
}
