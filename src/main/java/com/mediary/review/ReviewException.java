package com.mediary.review;

import org.springframework.http.HttpStatus;

final class ReviewException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    ReviewException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    HttpStatus status() {
        return status;
    }

    String code() {
        return code;
    }

    static ReviewException invalid(String message) {
        return new ReviewException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message);
    }

    static ReviewException notFound(String message) {
        return new ReviewException(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }
}
