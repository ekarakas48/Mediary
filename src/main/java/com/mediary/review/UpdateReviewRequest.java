package com.mediary.review;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

public record UpdateReviewRequest(
        String status,
        JsonNode rating,
        @JsonProperty("review_text") String reviewText
) {}
