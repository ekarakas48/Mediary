package com.mediary.media;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MediaControllerTest {

    private MediaRepository mediaRepository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mediaRepository = mock(MediaRepository.class);
        MediaService mediaService = new MediaService(mediaRepository);
        MediaController controller = new MediaController(mediaService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void shouldReturnFilteredMediaList() throws Exception {
        when(mediaRepository.search(any(MediaSearchCriteria.class))).thenReturn(List.of(
                Map.of(
                        "media_id", 1,
                        "title", "Inception",
                        "release_year", 2010,
                        "genre", "Sci-Fi",
                        "media_type", "Movie",
                        "average_rating", new BigDecimal("0.00")
                )
        ));

        mockMvc.perform(get("/api/media")
                        .param("q", "Incep")
                        .param("media_type", "Movie")
                        .param("genre", "Sci-Fi")
                        .param("year_from", "2000")
                        .param("year_to", "2015")
                        .param("min_rating", "0")
                        .param("sort", "year_desc")
                        .param("limit", "10")
                        .param("director", "Christopher Nolan"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].media_id").value(1))
                .andExpect(jsonPath("$[0].title").value("Inception"))
                .andExpect(jsonPath("$[0].media_type").value("Movie"));
    }

    @Test
    void shouldReturnDatabaseFilterOptions() throws Exception {
        when(mediaRepository.findFilterOptions("Movie")).thenReturn(Map.of(
                "genres", List.of("Sci-Fi"),
                "years", List.of(2010),
                "directors", List.of("Christopher Nolan"),
                "authors", List.of(),
                "publishers", List.of()
        ));

        mockMvc.perform(get("/api/media/filters").param("media_type", "Movie"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.genres[0]").value("Sci-Fi"))
                .andExpect(jsonPath("$.years[0]").value(2010))
                .andExpect(jsonPath("$.directors[0]").value("Christopher Nolan"));
    }

    @Test
    void shouldReturn400ForInvalidMediaTypeOnFiltersEndpoint() throws Exception {
        mockMvc.perform(get("/api/media/filters").param("media_type", "Podcast"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_ERROR"));
    }

    @Test
    void shouldReturn400ForInvalidMediaType() throws Exception {
        mockMvc.perform(get("/api/media").param("media_type", "Anime"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void shouldReturn400ForInvalidSort() throws Exception {
        mockMvc.perform(get("/api/media").param("sort", "random_sql"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_ERROR"));
    }

    @Test
    void shouldReturn400ForInvalidYearRange() throws Exception {
        mockMvc.perform(get("/api/media")
                        .param("year_from", "2022")
                        .param("year_to", "2010"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_ERROR"));
    }

    @Test
    void shouldReturn400ForNonNumericYearParam() throws Exception {
        mockMvc.perform(get("/api/media").param("year_from", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter: year_from"));
    }

    @Test
    void shouldReturn400ForOutOfRangeMinRating() throws Exception {
        mockMvc.perform(get("/api/media").param("min_rating", "12"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_ERROR"));
    }

    @Test
    void shouldReturn400ForOutOfRangeLimit() throws Exception {
        mockMvc.perform(get("/api/media").param("limit", "100"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_ERROR"));
    }
}
