package com.mediary.customlist;

import com.mediary.media.MediaValidationException;
import com.mediary.user.CurrentUserService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
public class CustomListService {

    private static final int MAX_LIST_NAME_LENGTH = 150;

    private final CustomListRepository repository;
    private final CurrentUserService currentUserService;

    public CustomListService(CustomListRepository repository, CurrentUserService currentUserService) {
        this.repository = repository;
        this.currentUserService = currentUserService;
    }

    public List<Map<String, Object>> getMyLists() {
        long userId = currentUserService.getCurrentUserId();
        return repository.findByUserId(userId);
    }

    @Transactional
    public Map<String, Object> createList(CustomListRequest request) {
        if (request == null) {
            throw new MediaValidationException("Request body is required");
        }
        String listName = validateListName(request.listName());
        String description = normalizeDescription(request.description());
        long userId = currentUserService.getCurrentUserId();

        long listId = repository.createList(userId, listName, description);
        return repository.findById(listId)
                .orElseThrow(() -> new IllegalStateException("Created list could not be reloaded: " + listId));
    }

    @Transactional
    public Map<String, Object> updateList(Long listId, CustomListRequest request) {
        validatePositiveId(listId, "list_id");
        if (request == null) {
            throw new MediaValidationException("Request body is required");
        }
        requireOwnedList(listId);

        String listName = validateListName(request.listName());
        String description = normalizeDescription(request.description());

        repository.updateList(listId, listName, description);
        return repository.findById(listId)
                .orElseThrow(() -> new CustomListNotFoundException("List not found with id: " + listId));
    }

    @Transactional
    public void deleteList(Long listId) {
        validatePositiveId(listId, "list_id");
        requireOwnedList(listId);
        repository.deleteList(listId);
    }

    public List<Map<String, Object>> getListItems(Long listId) {
        validatePositiveId(listId, "list_id");
        requireOwnedList(listId);
        return repository.findItemsByListId(listId);
    }

    @Transactional
    public Map<String, Object> addItemToList(Long listId, ListItemRequest request) {
        validatePositiveId(listId, "list_id");
        if (request == null) {
            throw new MediaValidationException("Request body is required");
        }
        validatePositiveId(request.mediaId(), "media_id");
        requireOwnedList(listId);

        long mediaId = request.mediaId();
        if (!repository.mediaExists(mediaId)) {
            throw new CustomListNotFoundException("Media not found with id: " + mediaId);
        }

        try {
            repository.addItem(listId, mediaId);
        } catch (DuplicateKeyException ex) {
            throw new DuplicateListItemException("Media item " + mediaId + " is already in list " + listId);
        }

        return repository.findSingleItem(listId, mediaId)
                .orElseThrow(() -> new IllegalStateException("Added list item could not be reloaded"));
    }

    @Transactional
    public void removeItemFromList(Long listId, Long mediaId) {
        validatePositiveId(listId, "list_id");
        validatePositiveId(mediaId, "media_id");
        requireOwnedList(listId);

        int removed = repository.removeItem(listId, mediaId);
        if (removed == 0) {
            throw new CustomListNotFoundException("Media item " + mediaId + " is not in list " + listId);
        }
    }

    private void requireOwnedList(long listId) {
        long currentUserId = currentUserService.getCurrentUserId();
        long ownerId = repository.findOwnerId(listId)
                .orElseThrow(() -> new CustomListNotFoundException("List not found with id: " + listId));
        if (ownerId != currentUserId) {
            throw new CustomListForbiddenException("You do not have permission to access this list");
        }
    }

    private void validatePositiveId(Long id, String fieldName) {
        if (id == null || id <= 0) {
            throw new MediaValidationException(fieldName + " must be a positive integer");
        }
    }

    private String validateListName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new MediaValidationException("list_name is required");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > MAX_LIST_NAME_LENGTH) {
            throw new MediaValidationException("list_name must be at most " + MAX_LIST_NAME_LENGTH + " characters");
        }
        return trimmed;
    }

    private String normalizeDescription(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
