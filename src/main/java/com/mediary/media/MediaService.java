package com.mediary.media;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class MediaService {
    private static final Set<String> ALLOWED_MEDIA_TYPES = Set.of("Movie", "TV_Show", "Book");
    private static final int MIN_YEAR = 1;
    private static final int MAX_YEAR = 9999;
    private static final BigDecimal MIN_RATING = BigDecimal.ZERO;
    private static final BigDecimal MAX_RATING = BigDecimal.TEN;
    private static final int DEFAULT_LIMIT = 50;
    private static final int MIN_LIMIT = 1;
    private static final int MAX_LIMIT = 50;

    private final MediaRepository mediaRepository;

    public MediaService(MediaRepository mediaRepository) {
        this.mediaRepository = mediaRepository;
    }

    public List<Map<String, Object>> searchMedia(
            String q,
            String mediaType,
            String genre,
            Integer yearFrom,
            Integer yearTo,
            BigDecimal minRating,
            String sort,
            Integer limit
    ) {
        return searchMedia(
                q, mediaType, genre, yearFrom, yearTo, minRating, sort, limit,
                null, null, null, null, null, null, null, null
        );
    }

    public List<Map<String, Object>> searchMedia(
            String q,
            String mediaType,
            String genre,
            Integer yearFrom,
            Integer yearTo,
            BigDecimal minRating,
            String sort,
            Integer limit,
            String director,
            Integer minDuration,
            Integer maxDuration,
            Integer minSeasons,
            String author,
            String publisher,
            Integer minPages,
            Integer maxPages
    ) {
        String normalizedQuery = normalizeBlank(q);
        String normalizedType = validateMediaType(mediaType);
        String normalizedGenre = normalizeBlank(genre);
        validateYears(yearFrom, yearTo);
        validateMinRating(minRating);
        MediaSearchCriteria.MediaSort validatedSort = MediaSearchCriteria.MediaSort.fromParam(sort);
        int validatedLimit = validateLimit(limit);

        validatePositiveRange("min_duration", minDuration, "max_duration", maxDuration);
        validatePositive("min_seasons", minSeasons);
        validatePositiveRange("min_pages", minPages, "max_pages", maxPages);

        MediaSearchCriteria criteria = new MediaSearchCriteria(
                normalizedQuery,
                normalizedType,
                normalizedGenre,
                yearFrom,
                yearTo,
                minRating,
                validatedSort,
                validatedLimit,
                normalizeBlank(director),
                minDuration,
                maxDuration,
                minSeasons,
                normalizeBlank(author),
                normalizeBlank(publisher),
                minPages,
                maxPages
        );

        return mediaRepository.search(criteria);
    }

    public Map<String, Object> getFilterOptions(String mediaType) {
        String normalizedType = validateMediaType(mediaType);
        return mediaRepository.findFilterOptions(normalizedType);
    }

    public Map<String, Object> getMediaDetail(Long mediaId) {
        if (mediaId == null || mediaId <= 0) {
            throw new MediaValidationException("media_id must be a positive integer");
        }
        return mediaRepository.findByIdWithDetails(mediaId)
                .orElseThrow(() -> new MediaNotFoundException("Media not found with id: " + mediaId));
    }

    private String normalizeBlank(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String validateMediaType(String mediaType) {
        String normalized = normalizeBlank(mediaType);
        if (normalized == null) {
            return null;
        }
        if (!ALLOWED_MEDIA_TYPES.contains(normalized)) {
            throw new MediaValidationException(
                    "Invalid media_type. Allowed values: Movie, TV_Show, Book"
            );
        }
        return normalized;
    }

    private void validateYears(Integer yearFrom, Integer yearTo) {
        if (yearFrom != null && (yearFrom < MIN_YEAR || yearFrom > MAX_YEAR)) {
            throw new MediaValidationException("year_from must be between 1 and 9999");
        }
        if (yearTo != null && (yearTo < MIN_YEAR || yearTo > MAX_YEAR)) {
            throw new MediaValidationException("year_to must be between 1 and 9999");
        }
        if (yearFrom != null && yearTo != null && yearFrom > yearTo) {
            throw new MediaValidationException("year_from cannot be greater than year_to");
        }
    }

    private void validateMinRating(BigDecimal minRating) {
        if (minRating != null && (minRating.compareTo(MIN_RATING) < 0 || minRating.compareTo(MAX_RATING) > 0)) {
            throw new MediaValidationException("min_rating must be between 0 and 10");
        }
    }

    private int validateLimit(Integer limit) {
        if (limit == null) {
            return DEFAULT_LIMIT;
        }
        if (limit < MIN_LIMIT || limit > MAX_LIMIT) {
            throw new MediaValidationException("limit must be between 1 and 50");
        }
        return limit;
    }

    private void validatePositive(String name, Integer value) {
        if (value != null && value <= 0) {
            throw new MediaValidationException(name + " must be greater than 0");
        }
    }

    private void validatePositiveRange(String minName, Integer minVal, String maxName, Integer maxVal) {
        validatePositive(minName, minVal);
        validatePositive(maxName, maxVal);
        if (minVal != null && maxVal != null && minVal > maxVal) {
            throw new MediaValidationException(minName + " cannot be greater than " + maxName);
        }
    }
}
