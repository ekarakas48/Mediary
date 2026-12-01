package com.mediary.config;

import com.mediary.user.DatabaseUserDetailsService;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;

import org.springframework.test.web.servlet.MockMvc;

import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.sql.DataSource;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

@SpringBootTest(properties = "spring.sql.init.mode=never")
@AutoConfigureMockMvc
class SecurityConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DatabaseUserDetailsService databaseUserDetailsService;

    @MockitoBean
    private DataSource dataSource;

    @Test
    void shouldRejectLogoutWithoutCsrf() throws Exception {

        mockMvc.perform(
                post("/api/auth/logout")
                    .with(user("testuser").roles("STANDARD"))
        )
        .andExpect(status().isForbidden());
    }

    @Test
    void shouldLogoutWithValidCsrf() throws Exception {

        mockMvc.perform(
                post("/api/auth/logout")
                    .with(user("testuser").roles("STANDARD"))
                    .with(csrf())
        )
        .andExpect(status().isNoContent());
    }
}