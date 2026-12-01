package com.mediary.review;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;

import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.sql.init.mode=never")
@AutoConfigureMockMvc
class ReviewSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean ReviewService service;
    @MockitoBean DataSource dataSource;

    @Test
    void privateEndpointsRequireAuthentication() throws Exception {
        mvc.perform(get("/api/library")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
        mvc.perform(post("/api/reviews").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/reviews")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
        mvc.perform(put("/api/reviews/3").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/reviews/3").with(csrf())).andExpect(status().isUnauthorized());
    }

    @Test
    void authenticatedWritesRequireCsrf() throws Exception {
        mvc.perform(post("/api/reviews").with(user("reader"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("FORBIDDEN"));
        mvc.perform(put("/api/reviews/3").with(user("reader"))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/reviews/3").with(user("reader"))).andExpect(status().isForbidden());
    }

    @Test
    void mediaReviewsArePublic() throws Exception {
        when(service.publicReviews(3)).thenReturn(List.of(Map.of("review_id", 9, "username", "reader")));
        mvc.perform(get("/api/media/3/reviews")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").value("reader"));
    }

    @Test
    void rendersReviewEditorOnBothDetailRoutes() throws Exception {
        mvc.perform(get("/").param("media", "3"))
                .andExpect(status().isOk())
                .andExpect(rendersRatingStars())
                .andExpect(content().string(containsString("Community Reviews")));
        mvc.perform(get("/media/3").with(user("reader")))
                .andExpect(status().isOk())
                .andExpect(rendersRatingStars())
                .andExpect(content().string(containsString("Community Reviews")));
    }

    @Test
    void libraryPageRequiresSessionAndRendersSharedEditor() throws Exception {
        mvc.perform(get("/library").accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get("/library").with(user("reader")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Filter by Status")))
                .andExpect(rendersRatingStars())
                .andExpect(content().string(containsString("/js/reviews.js")));
        mvc.perform(get("/js/reviews.js")).andExpect(status().isOk());
    }

    private ResultMatcher rendersRatingStars() {
        return result -> {
            String html = result.getResponse().getContentAsString();
            assertEquals(10L, java.util.regex.Pattern.compile("name=\"rating\"").matcher(html).results().count());
            for (int score = 1; score <= 10; score++) {
                assertTrue(html.contains("aria-label=\"" + score + " out of 10\""));
            }
            assertTrue(html.contains("Clear rating"));
            assertTrue(html.contains("data-review-view"));
            assertTrue(html.contains("data-review-saved-stars"));
            assertTrue(html.contains("Edit Entry"));
            assertTrue(html.contains("Delete Entry"));
        };
    }
}
