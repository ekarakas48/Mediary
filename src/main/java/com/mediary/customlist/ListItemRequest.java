package com.mediary.customlist;

import com.fasterxml.jackson.annotation.JsonProperty;

public record ListItemRequest(
        @JsonProperty("media_id") Long mediaId
) {
}
