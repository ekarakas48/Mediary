package com.mediary.review;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ReviewController {
    private final ReviewService service;

    public ReviewController(ReviewService service) {
        this.service = service;
    }

    @PostMapping("/reviews")
    public ResponseEntity<Map<String, Object>> create(@RequestBody CreateReviewRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @PutMapping("/reviews/{reviewId}")
    public Map<String, Object> update(@PathVariable long reviewId, @RequestBody UpdateReviewRequest request) {
        return service.update(reviewId, request);
    }

    @DeleteMapping("/reviews/{reviewId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long reviewId) {
        service.delete(reviewId);
    }

    @GetMapping("/media/{mediaId}/reviews")
    public List<Map<String, Object>> publicReviews(@PathVariable long mediaId) {
        return service.publicReviews(mediaId);
    }

    @GetMapping("/library")
    public List<Map<String, Object>> library(@RequestParam(required = false) String status) {
        return service.library(status);
    }

    @ExceptionHandler(ReviewException.class)
    ResponseEntity<Map<String, String>> handleReviewError(ReviewException ex) {
        return ResponseEntity.status(ex.status()).body(Map.of("error", ex.code(), "message", ex.getMessage()));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<Map<String, String>> handleInvalidRequest() {
        return handleReviewError(ReviewException.invalid("Invalid request body or path parameter"));
    }
}
