package com.mediary.admin;

import com.mediary.media.MediaNotFoundException;
import com.mediary.media.MediaRepository;
import com.mediary.media.MediaValidationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminMediaServiceTest {

    private AdminMediaRepository adminRepo;
    private MediaRepository mediaRepo;
    private AdminMediaService service;

    @BeforeEach
    void setUp() {
        adminRepo = mock(AdminMediaRepository.class);
        mediaRepo = mock(MediaRepository.class);
        service = new AdminMediaService(adminRepo, mediaRepo);
    }

    @Test
    void shouldCreateMovieWithMatchingSubtypeOnly() {
        when(adminRepo.insertMedia("Interstellar", 2014, "Sci-Fi", "Space epic", "Movie")).thenReturn(10L);
        when(mediaRepo.findByIdWithDetails(10L)).thenReturn(Optional.of(Map.of("media_id", 10L, "title", "Interstellar")));

        AdminMediaRequest req = new AdminMediaRequest(
                "Interstellar", 2014, "Sci-Fi", "Space epic", "Movie",
                Map.of("duration_minutes", 169, "director", "Christopher Nolan")
        );

        Map<String, Object> created = service.createMedia(req);

        assertEquals(10L, created.get("media_id"));
        verify(adminRepo).insertMedia("Interstellar", 2014, "Sci-Fi", "Space epic", "Movie");
        verify(adminRepo).insertMovie(10L, 169, "Christopher Nolan");
        verify(adminRepo, never()).insertTvShow(anyLong(), anyInt(), anyInt());
        verify(adminRepo, never()).insertBook(anyLong(), anyInt(), any(), any());
    }

    @Test
    void shouldCreateTvShowWithMatchingSubtypeOnly() {
        when(adminRepo.insertMedia("Dark", 2017, "Sci-Fi", "Time travel mystery", "TV_Show")).thenReturn(11L);
        when(mediaRepo.findByIdWithDetails(11L)).thenReturn(Optional.of(Map.of("media_id", 11L, "title", "Dark")));

        AdminMediaRequest req = new AdminMediaRequest(
                "Dark", 2017, "Sci-Fi", "Time travel mystery", "TV_Show",
                Map.of("season_count", 3, "episode_count", 26)
        );

        Map<String, Object> created = service.createMedia(req);

        assertEquals(11L, created.get("media_id"));
        verify(adminRepo).insertTvShow(11L, 3, 26);
        verify(adminRepo, never()).insertMovie(anyLong(), anyInt(), any());
        verify(adminRepo, never()).insertBook(anyLong(), anyInt(), any(), any());
    }

    @Test
    void shouldCreateBookWithOptionalNullPublisher() {
        when(adminRepo.insertMedia("Neuromancer", 1984, "Sci-Fi", null, "Book")).thenReturn(12L);
        when(mediaRepo.findByIdWithDetails(12L)).thenReturn(Optional.of(Map.of("media_id", 12L, "title", "Neuromancer")));

        Map<String, Object> details = new HashMap<>();
        details.put("page_count", 271);
        details.put("author", "William Gibson");
        details.put("publisher", null);

        AdminMediaRequest req = new AdminMediaRequest("Neuromancer", 1984, "Sci-Fi", null, "Book", details);

        Map<String, Object> created = service.createMedia(req);

        assertEquals(12L, created.get("media_id"));
        verify(adminRepo).insertBook(12L, 271, "William Gibson", null);
    }

    @Test
    void shouldRejectChangingMediaTypeOnUpdate() {
        when(adminRepo.findMediaTypeById(1L)).thenReturn(Optional.of("Movie"));

        AdminMediaRequest req = new AdminMediaRequest(
                "Inception", 2010, "Sci-Fi", "Dream", "Book",
                Map.of("page_count", 300, "author", "Someone")
        );

        MediaValidationException ex = assertThrows(MediaValidationException.class, () -> service.updateMedia(1L, req));
        assertTrue(ex.getMessage().contains("Changing media_type is not allowed"));
        verify(adminRepo, never()).updateMedia(anyLong(), any(), any(), any(), any());
    }

    @Test
    void shouldRejectInvalidSubtypeValuesWithoutTouchingDatabase() {
        AdminMediaRequest badDuration = new AdminMediaRequest(
                "Bad Film", 2020, "Drama", null, "Movie",
                Map.of("duration_minutes", 0, "director", "Dir")
        );
        AdminMediaRequest badPages = new AdminMediaRequest(
                "Bad Book", 2020, "Drama", null, "Book",
                Map.of("page_count", -5, "author", "Auth")
        );
        AdminMediaRequest badSeasons = new AdminMediaRequest(
                "Bad Show", 2020, "Drama", null, "TV_Show",
                Map.of("season_count", 0, "episode_count", 10)
        );
        AdminMediaRequest missingDirector = new AdminMediaRequest(
                "No Dir", 2020, "Drama", null, "Movie",
                Map.of("duration_minutes", 120)
        );

        assertThrows(MediaValidationException.class, () -> service.createMedia(badDuration));
        assertThrows(MediaValidationException.class, () -> service.createMedia(badPages));
        assertThrows(MediaValidationException.class, () -> service.createMedia(badSeasons));
        assertThrows(MediaValidationException.class, () -> service.createMedia(missingDirector));
        verifyNoInteractions(adminRepo);
    }

    @Test
    void shouldThrowNotFoundOnUpdateAndDeleteOfMissingId() {
        when(adminRepo.findMediaTypeById(999L)).thenReturn(Optional.empty());
        when(adminRepo.deleteMedia(999L)).thenReturn(0);

        AdminMediaRequest req = new AdminMediaRequest(
                "Ghost", 2020, "Drama", null, "Movie",
                Map.of("duration_minutes", 100, "director", "Dir")
        );

        assertThrows(MediaNotFoundException.class, () -> service.updateMedia(999L, req));
        assertThrows(MediaNotFoundException.class, () -> service.deleteMedia(999L));
    }
}
