package com.mediary.media;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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

    @Test
    void shouldReturnMovieDetailById() throws Exception {
        when(mediaRepository.findByIdWithDetails(1L)).thenReturn(Optional.of(Map.of(
                "media_id", 1L,
                "title", "Inception",
                "release_year", 2010,
                "genre", "Sci-Fi",
                "summary", "Dream exploration",
                "media_type", "Movie",
                "average_rating", new BigDecimal("0.00"),
                "total_vote_count", 0,
                "details", Map.of("duration_minutes", 148, "director", "Christopher Nolan")
        )));

        mockMvc.perform(get("/api/media/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.media_id").value(1))
                .andExpect(jsonPath("$.title").value("Inception"))
                .andExpect(jsonPath("$.details.duration_minutes").value(148))
                .andExpect(jsonPath("$.details.director").value("Christopher Nolan"));
    }

    @Test
    void shouldReturnTvShowDetailById() throws Exception {
        when(mediaRepository.findByIdWithDetails(2L)).thenReturn(Optional.of(Map.of(
                "media_id", 2L,
                "title", "Breaking Bad",
                "release_year", 2008,
                "genre", "Drama",
                "summary", "Crime drama series",
                "media_type", "TV_Show",
                "average_rating", new BigDecimal("0.00"),
                "total_vote_count", 0,
                "details", Map.of("season_count", 5, "episode_count", 62)
        )));

        mockMvc.perform(get("/api/media/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.media_type").value("TV_Show"))
                .andExpect(jsonPath("$.details.season_count").value(5))
                .andExpect(jsonPath("$.details.episode_count").value(62));
    }

    @Test
    void shouldReturnBookDetailById() throws Exception {
        when(mediaRepository.findByIdWithDetails(3L)).thenReturn(Optional.of(Map.of(
                "media_id", 3L,
                "title", "Dune",
                "release_year", 1965,
                "genre", "Sci-Fi",
                "summary", "Science fiction novel",
                "media_type", "Book",
                "average_rating", new BigDecimal("0.00"),
                "total_vote_count", 0,
                "details", Map.of("page_count", 412, "author", "Frank Herbert", "publisher", "Chilton Books")
        )));

        mockMvc.perform(get("/api/media/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.media_type").value("Book"))
                .andExpect(jsonPath("$.details.page_count").value(412))
                .andExpect(jsonPath("$.details.author").value("Frank Herbert"))
                .andExpect(jsonPath("$.details.publisher").value("Chilton Books"));
    }

    @Test
    void shouldReturn404WhenMediaIdNotFound() throws Exception {
        when(mediaRepository.findByIdWithDetails(999L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/media/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void shouldReturn400ForNonNumericMediaId() throws Exception {
        mockMvc.perform(get("/api/media/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_ERROR"));
    }
}
