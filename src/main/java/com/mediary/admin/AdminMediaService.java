package com.mediary.admin;

import com.mediary.media.MediaNotFoundException;
import com.mediary.media.MediaRepository;
import com.mediary.media.MediaValidationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Set;

@Service
public class AdminMediaService {

    private static final Set<String> ALLOWED_MEDIA_TYPES = Set.of("Movie", "TV_Show", "Book");
    private static final int MIN_YEAR = 1;
    private static final int MAX_YEAR = 9999;

    private final AdminMediaRepository adminMediaRepository;
    private final MediaRepository mediaRepository;

    public AdminMediaService(AdminMediaRepository adminMediaRepository, MediaRepository mediaRepository) {
        this.adminMediaRepository = adminMediaRepository;
        this.mediaRepository = mediaRepository;
    }

    @Transactional
    public Map<String, Object> createMedia(AdminMediaRequest request) {
        if (request == null) {
            throw new MediaValidationException("Request body is required");
        }

        String title = requireNonBlank(request.title(), "title", 255);
        String mediaType = requireValidMediaType(request.mediaType());
        Integer releaseYear = validateReleaseYear(request.releaseYear());
        String genre = normalizeOptional(request.genre(), "genre", 80);
        String summary = normalizeOptionalText(request.summary());
        Map<String, Object> details = requireDetails(request.details());

        ValidatedSubtype subtype = validateSubtypeDetails(mediaType, details);

        long mediaId = adminMediaRepository.insertMedia(title, releaseYear, genre, summary, mediaType);
        insertSubtype(mediaId, mediaType, subtype);

        return mediaRepository.findByIdWithDetails(mediaId)
                .orElseThrow(() -> new IllegalStateException("Created media could not be reloaded: " + mediaId));
    }

    @Transactional
    public Map<String, Object> updateMedia(Long mediaId, AdminMediaRequest request) {
        validatePositiveId(mediaId);
        if (request == null) {
            throw new MediaValidationException("Request body is required");
        }

        String existingType = adminMediaRepository.findMediaTypeById(mediaId)
                .orElseThrow(() -> new MediaNotFoundException("Media not found with id: " + mediaId));

        if (request.mediaType() != null && !request.mediaType().isBlank()) {
            String requestedType = requireValidMediaType(request.mediaType());
            if (!existingType.equals(requestedType)) {
                throw new MediaValidationException(
                        "Changing media_type is not allowed (existing: " + existingType + ", requested: " + requestedType + ")"
                );
            }
        }

        String title = requireNonBlank(request.title(), "title", 255);
        Integer releaseYear = validateReleaseYear(request.releaseYear());
        String genre = normalizeOptional(request.genre(), "genre", 80);
        String summary = normalizeOptionalText(request.summary());
        Map<String, Object> details = requireDetails(request.details());

        ValidatedSubtype subtype = validateSubtypeDetails(existingType, details);

        int updated = adminMediaRepository.updateMedia(mediaId, title, releaseYear, genre, summary);
        if (updated == 0) {
            throw new MediaNotFoundException("Media not found with id: " + mediaId);
        }
        updateSubtype(mediaId, existingType, subtype);

        return mediaRepository.findByIdWithDetails(mediaId)
                .orElseThrow(() -> new MediaNotFoundException("Media not found with id: " + mediaId));
    }

    @Transactional
    public void deleteMedia(Long mediaId) {
        validatePositiveId(mediaId);
        int deleted = adminMediaRepository.deleteMedia(mediaId);
        if (deleted == 0) {
            throw new MediaNotFoundException("Media not found with id: " + mediaId);
        }
    }

    private void insertSubtype(long mediaId, String mediaType, ValidatedSubtype subtype) {
        switch (mediaType) {
            case "Movie" -> adminMediaRepository.insertMovie(mediaId, subtype.durationMinutes(), subtype.director());
            case "TV_Show" -> adminMediaRepository.insertTvShow(mediaId, subtype.seasonCount(), subtype.episodeCount());
            case "Book" -> adminMediaRepository.insertBook(mediaId, subtype.pageCount(), subtype.author(), subtype.publisher());
            default -> throw new MediaValidationException("Unsupported media_type: " + mediaType);
        }
    }

    private void updateSubtype(long mediaId, String mediaType, ValidatedSubtype subtype) {
        int rows = switch (mediaType) {
            case "Movie" -> adminMediaRepository.updateMovie(mediaId, subtype.durationMinutes(), subtype.director());
            case "TV_Show" -> adminMediaRepository.updateTvShow(mediaId, subtype.seasonCount(), subtype.episodeCount());
            case "Book" -> adminMediaRepository.updateBook(mediaId, subtype.pageCount(), subtype.author(), subtype.publisher());
            default -> throw new MediaValidationException("Unsupported media_type: " + mediaType);
        };
        if (rows == 0) {
            // Repair missing subtype row atomically within the same transaction if needed.
            insertSubtype(mediaId, mediaType, subtype);
        }
    }

    private ValidatedSubtype validateSubtypeDetails(String mediaType, Map<String, Object> details) {
        return switch (mediaType) {
            case "Movie" -> {
                int duration = requirePositiveInt(details.get("duration_minutes"), "details.duration_minutes");
                String director = requireNonBlank(asString(details.get("director")), "details.director", 255);
                yield new ValidatedSubtype(duration, director, null, null, null, null, null);
            }
            case "TV_Show" -> {
                int seasons = requirePositiveInt(details.get("season_count"), "details.season_count");
                int episodes = requirePositiveInt(details.get("episode_count"), "details.episode_count");
                yield new ValidatedSubtype(null, null, seasons, episodes, null, null, null);
            }
            case "Book" -> {
                int pages = requirePositiveInt(details.get("page_count"), "details.page_count");
                String author = requireNonBlank(asString(details.get("author")), "details.author", 255);
                String publisher = normalizeOptional(asString(details.get("publisher")), "details.publisher", 255);
                yield new ValidatedSubtype(null, null, null, null, pages, author, publisher);
            }
            default -> throw new MediaValidationException(
                    "Invalid media_type. Allowed values: Movie, TV_Show, Book"
            );
        };
    }

    private void validatePositiveId(Long mediaId) {
        if (mediaId == null || mediaId <= 0) {
            throw new MediaValidationException("media_id must be a positive integer");
        }
    }

    private String requireValidMediaType(String mediaType) {
        if (mediaType == null || mediaType.isBlank()) {
            throw new MediaValidationException("media_type is required (Movie, TV_Show, Book)");
        }
        String trimmed = mediaType.trim();
        if (!ALLOWED_MEDIA_TYPES.contains(trimmed)) {
            throw new MediaValidationException("Invalid media_type. Allowed values: Movie, TV_Show, Book");
        }
        return trimmed;
    }

    private Integer validateReleaseYear(Integer releaseYear) {
        if (releaseYear != null && (releaseYear < MIN_YEAR || releaseYear > MAX_YEAR)) {
            throw new MediaValidationException("release_year must be between 1 and 9999");
        }
        return releaseYear;
    }

    private Map<String, Object> requireDetails(Map<String, Object> details) {
        if (details == null || details.isEmpty()) {
            throw new MediaValidationException("details object is required for the selected media_type");
        }
        return details;
    }

    private String requireNonBlank(String value, String fieldName, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new MediaValidationException(fieldName + " is required");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new MediaValidationException(fieldName + " must be at most " + maxLength + " characters");
        }
        return trimmed;
    }

    private String normalizeOptional(String value, String fieldName, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > maxLength) {
            throw new MediaValidationException(fieldName + " must be at most " + maxLength + " characters");
        }
        return trimmed;
    }

    private String normalizeOptionalText(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String asString(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof String s) {
            return s;
        }
        throw new MediaValidationException("Expected text value in details");
    }

    private int requirePositiveInt(Object raw, String fieldName) {
        if (raw == null) {
            throw new MediaValidationException(fieldName + " is required and must be a positive integer");
        }
        int parsed;
        if (raw instanceof Integer i) {
            parsed = i;
        } else if (raw instanceof Long l) {
            if (l > Integer.MAX_VALUE || l < Integer.MIN_VALUE) {
                throw new MediaValidationException(fieldName + " is out of range");
            }
            parsed = l.intValue();
        } else if (raw instanceof Number n) {
            double d = n.doubleValue();
            if (d != Math.floor(d) || Double.isInfinite(d)) {
                throw new MediaValidationException(fieldName + " must be an integer");
            }
            parsed = (int) d;
        } else if (raw instanceof String s) {
            try {
                parsed = Integer.parseInt(s.trim());
            } catch (NumberFormatException ex) {
                throw new MediaValidationException(fieldName + " must be a positive integer");
            }
        } else {
            throw new MediaValidationException(fieldName + " must be a positive integer");
        }

        if (parsed <= 0) {
            throw new MediaValidationException(fieldName + " must be greater than 0");
        }
        return parsed;
    }

    private record ValidatedSubtype(
            Integer durationMinutes,
            String director,
            Integer seasonCount,
            Integer episodeCount,
            Integer pageCount,
            String author,
            String publisher
    ) {
    }
}
