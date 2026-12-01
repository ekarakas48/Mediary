package com.mediary.user;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediary.testsupport.MediaryDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.TEXT_HTML;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@MediaryDatabaseTest
@AutoConfigureMockMvc
class AuthNavigationIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;

    @Test
    void registrationLoginAndLogoutUseTheExistingSessionContract() throws Exception {
        String username = "auth_" + UUID.randomUUID().toString().replace("-", "");
        String password = UUID.randomUUID().toString();
        try {
            mvc.perform(get("/register").accept(TEXT_HTML))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("data-auth-form=\"register\"")))
                    .andExpect(content().string(containsString("/js/auth.js")));
            mvc.perform(post("/api/auth/register").with(csrf())
                            .contentType(APPLICATION_JSON)
                            .content(json.writeValueAsString(new RegisterRequest(
                                    username, username + "@example.test", password))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.role").value("Standard"))
                    .andExpect(jsonPath("$.password_hash").doesNotHaveJsonPath())
                    .andExpect(result -> assertNull(result.getRequest().getUserPrincipal()));
            String hash = jdbc.queryForObject(
                    "SELECT password_hash FROM app_user WHERE username = ?", String.class, username);
            assertNotEquals(password, hash);
            assertTrue(encoder.matches(password, hash));

            mvc.perform(get("/login").param("registered", "").accept(TEXT_HTML))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Your account was created successfully")));
            mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());

            var login = mvc.perform(post("/api/auth/login").with(csrf())
                            .contentType(APPLICATION_JSON)
                            .content(json.writeValueAsString(new LoginRequest(username, password))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.role").value("Standard")).andReturn();
            var session = (MockHttpSession) login.getRequest().getSession(false);
            assertNotNull(session);
            mvc.perform(get("/").session(session).accept(TEXT_HTML))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("/js/auth.js")));
            mvc.perform(get("/api/auth/me").session(session))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.username").value(username));

            mvc.perform(post("/api/auth/logout").session(session).with(csrf()))
                    .andExpect(status().isNoContent());
            assertTrue(session.isInvalid());
            mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());

            assertEquals(1, jdbc.update(
                    "UPDATE app_user SET role = 'Admin' WHERE username = ? AND role = 'Standard'", username));
            var adminLogin = mvc.perform(post("/api/auth/login").with(csrf())
                            .contentType(APPLICATION_JSON)
                            .content(json.writeValueAsString(new LoginRequest(username, password))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.role").value("Admin")).andReturn();
            var adminSession = (MockHttpSession) adminLogin.getRequest().getSession(false);
            assertNotNull(adminSession);
            mvc.perform(get("/admin/media").session(adminSession).accept(TEXT_HTML))
                    .andExpect(status().isOk());
            mvc.perform(post("/api/auth/logout").session(adminSession).with(csrf()))
                    .andExpect(status().isNoContent());
            mvc.perform(get("/").accept(TEXT_HTML))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Create account")));
        } finally {
            jdbc.update("DELETE FROM app_user WHERE username = ?", username);
        }
    }
}
