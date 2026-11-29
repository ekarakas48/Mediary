package com.mediary.customlist;

import com.mediary.media.MediaValidationException;
import com.mediary.user.CurrentUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomListServiceTest {

    private CustomListRepository repository;
    private CurrentUserService currentUserService;
    private CustomListService service;

    @BeforeEach
    void setUp() {
        repository = mock(CustomListRepository.class);
        currentUserService = mock(CurrentUserService.class);
        service = new CustomListService(repository, currentUserService);
    }

    @Test
    void shouldCreateListForCurrentSessionUser() {
        when(currentUserService.getCurrentUserId()).thenReturn(7L);
        when(repository.createList(7L, "2026 Favorites", "My picks")).thenReturn(15L);
        when(repository.findById(15L)).thenReturn(Optional.of(Map.of(
                "list_id", 15L, "list_name", "2026 Favorites", "description", "My picks", "item_count", 0L
        )));

        Map<String, Object> created = service.createList(new CustomListRequest(" 2026 Favorites ", " My picks "));

        assertEquals(15L, created.get("list_id"));
        verify(repository).createList(7L, "2026 Favorites", "My picks");
    }

    @Test
    void shouldRejectBlankListName() {
        assertThrows(MediaValidationException.class, () -> service.createList(new CustomListRequest("   ", "desc")));
        verifyNoInteractions(repository);
    }

    @Test
    void shouldDenyCrossUserAccessWithForbiddenException() {
        when(currentUserService.getCurrentUserId()).thenReturn(2L);
        when(repository.findOwnerId(10L)).thenReturn(Optional.of(1L));

        assertThrows(CustomListForbiddenException.class, () -> service.getListItems(10L));
        assertThrows(CustomListForbiddenException.class,
                () -> service.updateList(10L, new CustomListRequest("Hacked", null)));
        assertThrows(CustomListForbiddenException.class, () -> service.deleteList(10L));
        assertThrows(CustomListForbiddenException.class, () -> service.addItemToList(10L, new ListItemRequest(1L)));
        assertThrows(CustomListForbiddenException.class, () -> service.removeItemFromList(10L, 1L));
    }

    @Test
    void shouldThrowConflictOnDuplicateListItem() {
        when(currentUserService.getCurrentUserId()).thenReturn(1L);
        when(repository.findOwnerId(10L)).thenReturn(Optional.of(1L));
        when(repository.mediaExists(1L)).thenReturn(true);
        doThrow(new DuplicateKeyException("Duplicate entry")).when(repository).addItem(10L, 1L);

        assertThrows(DuplicateListItemException.class, () -> service.addItemToList(10L, new ListItemRequest(1L)));
    }

    @Test
    void shouldThrowNotFoundWhenMediaDoesNotExist() {
        when(currentUserService.getCurrentUserId()).thenReturn(1L);
        when(repository.findOwnerId(10L)).thenReturn(Optional.of(1L));
        when(repository.mediaExists(999L)).thenReturn(false);

        assertThrows(CustomListNotFoundException.class, () -> service.addItemToList(10L, new ListItemRequest(999L)));
        verify(repository, never()).addItem(anyLong(), anyLong());
    }

    @Test
    void shouldReturnItemsForListOwner() {
        when(currentUserService.getCurrentUserId()).thenReturn(1L);
        when(repository.findOwnerId(10L)).thenReturn(Optional.of(1L));
        when(repository.findItemsByListId(10L)).thenReturn(List.of(Map.of("media_id", 1L, "title", "Inception")));

        List<Map<String, Object>> items = service.getListItems(10L);

        assertEquals(1, items.size());
        assertEquals("Inception", items.get(0).get("title"));
    }
}
