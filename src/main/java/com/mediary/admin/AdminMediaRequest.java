package com.mediary.admin;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

public record AdminMediaRequest(
        @JsonProperty("title") String title,
        @JsonProperty("release_year") Integer releaseYear,
        @JsonProperty("genre") String genre,
        @JsonProperty("summary") String summary,
        @JsonProperty("media_type") String mediaType,
        @JsonProperty("details") Map<String, Object> details
) {
}
