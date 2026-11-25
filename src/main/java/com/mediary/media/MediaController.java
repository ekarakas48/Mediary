package com.mediary.media;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/media")
public class MediaController {
    private final MediaService mediaService;

    public MediaController(MediaService mediaService) {
        this.mediaService = mediaService;
    }

    @GetMapping
    public List<Map<String, Object>> list(
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "media_type", required = false) String mediaType,
            @RequestParam(name = "genre", required = false) String genre,
            @RequestParam(name = "year_from", required = false) Integer yearFrom,
            @RequestParam(name = "year_to", required = false) Integer yearTo,
            @RequestParam(name = "min_rating", required = false) BigDecimal minRating,
            @RequestParam(name = "sort", required = false) String sort,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestParam(name = "director", required = false) String director,
            @RequestParam(name = "min_duration", required = false) Integer minDuration,
            @RequestParam(name = "max_duration", required = false) Integer maxDuration,
            @RequestParam(name = "min_seasons", required = false) Integer minSeasons,
            @RequestParam(name = "author", required = false) String author,
            @RequestParam(name = "publisher", required = false) String publisher,
            @RequestParam(name = "min_pages", required = false) Integer minPages,
            @RequestParam(name = "max_pages", required = false) Integer maxPages
    ) {
        return mediaService.searchMedia(
                q,
                mediaType,
                genre,
                yearFrom,
                yearTo,
                minRating,
                sort,
                limit,
                director,
                minDuration,
                maxDuration,
                minSeasons,
                author,
                publisher,
                minPages,
                maxPages
        );
    }

    @GetMapping("/filters")
    public Map<String, Object> filterOptions(
            @RequestParam(name = "media_type", required = false) String mediaType
    ) {
        return mediaService.getFilterOptions(mediaType);
    }

    @GetMapping("/{mediaId}")
    public Map<String, Object> getById(@PathVariable("mediaId") Long mediaId) {
        return mediaService.getMediaDetail(mediaId);
    }

    @ExceptionHandler(MediaNotFoundException.class)
    public ResponseEntity<Map<String, String>> handleNotFound(MediaNotFoundException ex) {
        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(Map.of(
                        "error", "NOT_FOUND",
                        "message", ex.getMessage()
                ));
    }

    @ExceptionHandler(MediaValidationException.class)
    public ResponseEntity<Map<String, String>> handleValidationException(MediaValidationException ex) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(Map.of(
                        "error", "VALIDATION_ERROR",
                        "message", ex.getMessage()
                ));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        String paramName = ex.getName() != null ? ex.getName() : "parameter";
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(Map.of(
                        "error", "VALIDATION_ERROR",
                        "message", "Invalid value for parameter: " + paramName
                ));
    }
}
