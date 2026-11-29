package com.mediary.media;

import java.math.BigDecimal;

public record MediaSearchCriteria(
        String query,
        String mediaType,
        String genre,
        Integer yearFrom,
        Integer yearTo,
        BigDecimal minRating,
        MediaSort sort,
        int limit,
        String director,
        Integer minDuration,
        Integer maxDuration,
        Integer minSeasons,
        String author,
        String publisher,
        Integer minPages,
        Integer maxPages
) {
    public enum MediaSort {
        TITLE_ASC("title_asc", "m.title ASC, m.media_id ASC"),
        TITLE_DESC("title_desc", "m.title DESC, m.media_id ASC"),
        YEAR_DESC("year_desc", "m.release_year DESC, m.title ASC, m.media_id ASC"),
        RATING_DESC("rating_desc", "m.average_rating DESC, m.title ASC, m.media_id ASC");

        private final String paramValue;
        private final String orderByClause;

        MediaSort(String paramValue, String orderByClause) {
            this.paramValue = paramValue;
            this.orderByClause = orderByClause;
        }

        public String getParamValue() {
            return paramValue;
        }

        public String getOrderByClause() {
            return orderByClause;
        }

        public static MediaSort fromParam(String raw) {
            if (raw == null || raw.isBlank()) {
                return TITLE_ASC;
            }
            String normalized = raw.trim();
            for (MediaSort option : values()) {
                if (option.paramValue.equals(normalized)) {
                    return option;
                }
            }
            throw new MediaValidationException(
                    "Invalid sort value. Allowed values: title_asc, title_desc, year_desc, rating_desc"
            );
        }
    }
}
