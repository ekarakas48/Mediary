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
        assertTrue(sql.contains("ORDER BY m.title ASC, m.media_id ASC"));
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
        assertTrue(sql.contains("AND m.title LIKE ?"));
        assertTrue(sql.contains("AND m.media_type = ?"));
        assertTrue(sql.contains("AND m.genre LIKE ?"));
        assertTrue(sql.contains("AND m.release_year >= ?"));
        assertTrue(sql.contains("AND m.release_year <= ?"));
        assertTrue(sql.contains("AND m.average_rating >= ?"));
        assertTrue(sql.contains("ORDER BY m.average_rating DESC, m.title ASC, m.media_id ASC"));
        assertTrue(sql.contains("LIMIT ?"));
        assertFalse(sql.contains("Incep"));
        assertFalse(sql.contains("Sci-Fi"));

        assertArrayEquals(
                new Object[]{"%Incep%", "Movie", "%Sci-Fi%", 2000, 2015, new BigDecimal("7.5"), 20},
                paramsCaptor.getValue()
        );
    }

    @Test
    void shouldSupportSubtypeFiltersWithParameterizedExistsSubqueries() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        mediaService.searchMedia(
                null, "Movie", null, null, null, null, "title_asc", 50,
                "Nolan", 90, 150, null, null, null, null, null
        );
        mediaService.searchMedia(
                null, "TV_Show", null, null, null, null, "title_asc", 50,
                null, null, null, 5, null, null, null, null
        );
        mediaService.searchMedia(
                null, "Book", null, null, null, null, "title_asc", 50,
                null, null, null, null, "Herbert", "Chilton", 250, 500
        );

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> paramsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, times(3)).queryForList(sqlCaptor.capture(), paramsCaptor.capture());

        List<String> queries = sqlCaptor.getAllValues();
        assertTrue(queries.get(0).contains("EXISTS (SELECT 1 FROM movie mv"));
        assertTrue(queries.get(0).contains("mv.director LIKE ?"));
        assertTrue(queries.get(0).contains("mv.duration_minutes >= ?"));
        assertTrue(queries.get(0).contains("mv.duration_minutes <= ?"));
        assertArrayEquals(new Object[]{"Movie", "%Nolan%", 90, 150, 50}, paramsCaptor.getAllValues().get(0));

        assertTrue(queries.get(1).contains("EXISTS (SELECT 1 FROM tv_show tv"));
        assertTrue(queries.get(1).contains("tv.season_count >= ?"));
        assertArrayEquals(new Object[]{"TV_Show", 5, 50}, paramsCaptor.getAllValues().get(1));

        assertTrue(queries.get(2).contains("EXISTS (SELECT 1 FROM book b"));
        assertTrue(queries.get(2).contains("b.author LIKE ?"));
        assertTrue(queries.get(2).contains("b.publisher LIKE ?"));
        assertTrue(queries.get(2).contains("b.page_count >= ?"));
        assertTrue(queries.get(2).contains("b.page_count <= ?"));
        assertArrayEquals(new Object[]{"Book", "%Herbert%", "%Chilton%", 250, 500, 50}, paramsCaptor.getAllValues().get(2));
    }

    @Test
    void shouldSupportAllAllowedSortOptions() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        mediaService.searchMedia(null, "TV_Show", null, null, null, null, "title_desc", 10);
        mediaService.searchMedia(null, "Book", null, null, null, null, "year_desc", 5);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).queryForList(sqlCaptor.capture(), any(Object[].class));

        List<String> queries = sqlCaptor.getAllValues();
        assertTrue(queries.get(0).contains("ORDER BY m.title DESC, m.media_id ASC"));
        assertTrue(queries.get(1).contains("ORDER BY m.release_year DESC, m.title ASC, m.media_id ASC"));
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

    @Test
    void shouldRejectInvalidSubtypeRanges() {
        assertThrows(
                MediaValidationException.class,
                () -> mediaService.searchMedia(null, "Movie", null, null, null, null, null, null,
                        null, 180, 90, null, null, null, null, null)
        );
        assertThrows(
                MediaValidationException.class,
                () -> mediaService.searchMedia(null, "TV_Show", null, null, null, null, null, null,
                        null, null, null, 0, null, null, null, null)
        );
        assertThrows(
                MediaValidationException.class,
                () -> mediaService.searchMedia(null, "Book", null, null, null, null, null, null,
                        null, null, null, null, null, null, 500, 100)
        );
        verifyNoInteractions(jdbc);
    }
}
