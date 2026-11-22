package com.mediary.media;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class MediaServiceTest {

    private JdbcTemplate jdbc;
    private MediaService mediaService;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        MediaRepository repository = new MediaRepository(jdbc);
        mediaService = new MediaService(repository);
    }

    @Test
    void shouldUseDefaultsWhenNoFiltersProvided() {
        List<Map<String, Object>> expected = List.of(
                Map.of("media_id", 1L, "title", "Inception", "media_type", "Movie")
        );
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(expected);

        List<Map<String, Object>> result = mediaService.searchMedia(
                null, null, null, null, null, null, null, null
        );

        assertEquals(expected, result);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> paramsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).queryForList(sqlCaptor.capture(), paramsCaptor.capture());

        String sql = sqlCaptor.getValue();
        assertTrue(sql.contains("ORDER BY title ASC, media_id ASC"));
        assertTrue(sql.contains("LIMIT ?"));
        assertArrayEquals(new Object[]{50}, paramsCaptor.getValue());
    }

    @Test
    void shouldApplyAllFiltersWithParameterizedSqlAndAllowlistSort() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        mediaService.searchMedia(
                " Incep ",
                "Movie",
                "Sci-Fi",
                2000,
                2015,
                new BigDecimal("7.5"),
                "rating_desc",
                20
        );

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> paramsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).queryForList(sqlCaptor.capture(), paramsCaptor.capture());

        String sql = sqlCaptor.getValue();
        assertTrue(sql.contains("AND title LIKE ?"));
        assertTrue(sql.contains("AND media_type = ?"));
        assertTrue(sql.contains("AND genre LIKE ?"));
        assertTrue(sql.contains("AND release_year >= ?"));
        assertTrue(sql.contains("AND release_year <= ?"));
        assertTrue(sql.contains("AND average_rating >= ?"));
        assertTrue(sql.contains("ORDER BY average_rating DESC, title ASC, media_id ASC"));
        assertTrue(sql.contains("LIMIT ?"));
        assertFalse(sql.contains("Incep"));
        assertFalse(sql.contains("Sci-Fi"));

        assertArrayEquals(
                new Object[]{"%Incep%", "Movie", "%Sci-Fi%", 2000, 2015, new BigDecimal("7.5"), 20},
                paramsCaptor.getValue()
        );
    }

    @Test
    void shouldSupportAllAllowedSortOptions() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        mediaService.searchMedia(null, "TV_Show", null, null, null, null, "title_desc", 10);
        mediaService.searchMedia(null, "Book", null, null, null, null, "year_desc", 5);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).queryForList(sqlCaptor.capture(), any(Object[].class));

        List<String> queries = sqlCaptor.getAllValues();
        assertTrue(queries.get(0).contains("ORDER BY title DESC, media_id ASC"));
        assertTrue(queries.get(1).contains("ORDER BY release_year DESC, title ASC, media_id ASC"));
    }

    @Test
    void shouldRejectInvalidMediaType() {
        MediaValidationException ex = assertThrows(
                MediaValidationException.class,
                () -> mediaService.searchMedia(null, "Podcast", null, null, null, null, null, null)
        );
        assertTrue(ex.getMessage().contains("media_type"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void shouldRejectInvalidOrSqlInjectionSortParam() {
        MediaValidationException ex = assertThrows(
                MediaValidationException.class,
                () -> mediaService.searchMedia(null, null, null, null, null, null, "title; DROP TABLE media;--", null)
        );
        assertTrue(ex.getMessage().contains("sort"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void shouldRejectInvalidYearRange() {
        MediaValidationException ex = assertThrows(
                MediaValidationException.class,
                () -> mediaService.searchMedia(null, null, null, 2020, 2010, null, null, null)
        );
        assertTrue(ex.getMessage().contains("year_from"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void shouldRejectOutOfRangeYears() {
        assertThrows(
                MediaValidationException.class,
                () -> mediaService.searchMedia(null, null, null, 0, null, null, null, null)
        );
        assertThrows(
                MediaValidationException.class,
                () -> mediaService.searchMedia(null, null, null, null, 10000, null, null, null)
        );
        verifyNoInteractions(jdbc);
    }

    @Test
    void shouldRejectOutOfRangeMinRating() {
        assertThrows(
                MediaValidationException.class,
                () -> mediaService.searchMedia(null, null, null, null, null, new BigDecimal("-0.1"), null, null)
        );
        assertThrows(
                MediaValidationException.class,
                () -> mediaService.searchMedia(null, null, null, null, null, new BigDecimal("10.1"), null, null)
        );
        verifyNoInteractions(jdbc);
    }

    @Test
    void shouldRejectOutOfRangeLimit() {
        assertThrows(
                MediaValidationException.class,
                () -> mediaService.searchMedia(null, null, null, null, null, null, null, 0)
        );
        assertThrows(
                MediaValidationException.class,
                () -> mediaService.searchMedia(null, null, null, null, null, null, null, 51)
        );
        verifyNoInteractions(jdbc);
    }
}
