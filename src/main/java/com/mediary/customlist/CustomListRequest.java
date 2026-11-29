package com.mediary.customlist;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CustomListRequest(
        @JsonProperty("list_name") String listName,
        @JsonProperty("description") String description
) {
}
