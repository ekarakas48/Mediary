package com.mediary.customlist;

import com.mediary.media.MediaValidationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/lists")
public class CustomListController {

    private final CustomListService customListService;

    public CustomListController(CustomListService customListService) {
        this.customListService = customListService;
    }

    @GetMapping
    public List<Map<String, Object>> getMyLists() {
        return customListService.getMyLists();
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> createList(@RequestBody CustomListRequest request) {
        Map<String, Object> created = customListService.createList(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{listId}")
    public ResponseEntity<Map<String, Object>> updateList(
            @PathVariable("listId") Long listId,
            @RequestBody CustomListRequest request
    ) {
        return ResponseEntity.ok(customListService.updateList(listId, request));
    }

    @DeleteMapping("/{listId}")
    public ResponseEntity<Void> deleteList(@PathVariable("listId") Long listId) {
        customListService.deleteList(listId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{listId}/items")
    public List<Map<String, Object>> getListItems(@PathVariable("listId") Long listId) {
        return customListService.getListItems(listId);
    }

    @PostMapping("/{listId}/items")
    public ResponseEntity<Map<String, Object>> addListItem(
            @PathVariable("listId") Long listId,
            @RequestBody ListItemRequest request
    ) {
        Map<String, Object> added = customListService.addItemToList(listId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(added);
    }

    @DeleteMapping("/{listId}/items/{mediaId}")
    public ResponseEntity<Void> removeListItem(
            @PathVariable("listId") Long listId,
            @PathVariable("mediaId") Long mediaId
    ) {
        customListService.removeItemFromList(listId, mediaId);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(MediaValidationException.class)
    public ResponseEntity<Map<String, String>> handleValidation(MediaValidationException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", "VALIDATION_ERROR", "message", ex.getMessage()));
    }

    @ExceptionHandler(CustomListForbiddenException.class)
    public ResponseEntity<Map<String, String>> handleForbidden(CustomListForbiddenException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("error", "FORBIDDEN", "message", ex.getMessage()));
    }

    @ExceptionHandler(CustomListNotFoundException.class)
    public ResponseEntity<Map<String, String>> handleNotFound(CustomListNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("error", "NOT_FOUND", "message", ex.getMessage()));
    }

    @ExceptionHandler(DuplicateListItemException.class)
    public ResponseEntity<Map<String, String>> handleDuplicate(DuplicateListItemException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("error", "CONFLICT", "message", ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        String name = ex.getName() != null ? ex.getName() : "parameter";
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", "VALIDATION_ERROR", "message", "Invalid value for parameter: " + name));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> handleUnreadableBody() {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", "VALIDATION_ERROR", "message", "Malformed JSON request body"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, String>> handleConstraintViolation() {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", "VALIDATION_ERROR", "message", "Database constraint violation"));
    }
}
