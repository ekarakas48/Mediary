package com.mediary.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.mediary.user.CurrentUserService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ReviewService {
    private static final Set<String> STATUSES = Set.of("Finished", "In_Progress", "Plan_to_Watch", "Plan_to_Read");

    private final ReviewRepository repository;
    private final CurrentUserService currentUser;

    public ReviewService(ReviewRepository repository, CurrentUserService currentUser) {
        this.repository = repository;
        this.currentUser = currentUser;
    }

    // READ_COMMITTED gives the aggregate query a fresh snapshot after waiting for the media lock.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> create(CreateReviewRequest request) {
        JsonNode id = request.mediaId();
        if (id == null || !id.isIntegralNumber() || !id.canConvertToLong()) {
            throw ReviewException.invalid("media_id must be a positive integer");
        }
        long mediaId = id.longValue();
        requirePositiveId(mediaId, "media_id");
        long userId = currentUser.getCurrentUserId();
        String mediaType = lockMedia(mediaId);
        validateStatusForMedia(request.status(), mediaType);
        Integer rating = validateRating(request.rating());
        validateText(request.reviewText());
        long reviewId;
        try {
            reviewId = repository.insert(userId, mediaId, request.status(), rating, request.reviewText());
        } catch (DuplicateKeyException ex) {
            throw new ReviewException(HttpStatus.CONFLICT, "CONFLICT", "You already have a review for this media");
        }
        repository.refreshAggregates(mediaId);
        return repository.findRecord(reviewId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> update(long reviewId, UpdateReviewRequest request) {
        long userId = currentUser.getCurrentUserId();
        LockedReview review = lockOwnedReview(reviewId, userId);
        validateStatusForMedia(request.status(), review.mediaType());
        Integer rating = validateRating(request.rating());
        validateText(request.reviewText());
        repository.update(reviewId, userId, request.status(), rating, request.reviewText());
        repository.refreshAggregates(review.mediaId());
        return repository.findRecord(reviewId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(long reviewId) {
        long userId = currentUser.getCurrentUserId();
        LockedReview review = lockOwnedReview(reviewId, userId);
        repository.delete(reviewId, userId);
        repository.refreshAggregates(review.mediaId());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Map<String, Object>> publicReviews(long mediaId) {
        requirePositiveId(mediaId, "media_id");
        if (!repository.mediaExists(mediaId)) {
            throw ReviewException.notFound("Media not found");
        }
        return repository.findPublicReviews(mediaId);
    }

    public List<Map<String, Object>> library(String status) {
        if (status != null) {
            validateStatus(status);
        }
        return repository.findLibrary(currentUser.getCurrentUserId(), status);
    }

    private LockedReview lockOwnedReview(long reviewId, long userId) {
        requirePositiveId(reviewId, "review_id");
        var identity = repository.findIdentity(reviewId, false)
                .orElseThrow(() -> ReviewException.notFound("Review not found"));
        requireOwner(identity, userId);
        // Follow the same media-first lock order as insert and admin media deletion.
        String mediaType = lockMedia(identity.mediaId());
        var locked = repository.findIdentity(reviewId, true)
                .orElseThrow(() -> ReviewException.notFound("Review not found"));
        requireOwner(locked, userId);
        if (locked.mediaId() != identity.mediaId()) {
            throw ReviewException.notFound("Review not found");
        }
        return new LockedReview(identity.mediaId(), mediaType);
    }

    private record LockedReview(long mediaId, String mediaType) {}

    private void requireOwner(ReviewRepository.ReviewIdentity identity, long userId) {
        if (identity.userId() != userId) {
            throw new ReviewException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Only the owner can change this review");
        }
    }

    private String lockMedia(long mediaId) {
        return repository.lockMedia(mediaId).orElseThrow(() -> ReviewException.notFound("Media not found"));
    }

    private void requirePositiveId(long id, String field) {
        if (id <= 0) {
            throw ReviewException.invalid(field + " must be a positive integer");
        }
    }

    private void validateStatus(String status) {
        if (status == null || !STATUSES.contains(status)) {
            throw ReviewException.invalid("status must be Finished, In_Progress, Plan_to_Watch or Plan_to_Read");
        }
    }

    private void validateStatusForMedia(String status, String mediaType) {
        validateStatus(status);
        if (("Plan_to_Read".equals(status) && !"Book".equals(mediaType))
                || ("Plan_to_Watch".equals(status) && "Book".equals(mediaType))) {
            throw ReviewException.invalid("status is incompatible with media_type");
        }
    }

    private Integer validateRating(JsonNode rating) {
        if (rating == null || rating.isNull()) {
            return null;
        }
        if (!rating.isIntegralNumber() || !rating.canConvertToInt()
                || rating.intValue() < 1 || rating.intValue() > 10) {
            throw ReviewException.invalid("Rating must be an integer between 1 and 10");
        }
        return rating.intValue();
    }

    private void validateText(String text) {
        if (text != null && text.getBytes(StandardCharsets.UTF_8).length > 65_535) {
            throw ReviewException.invalid("review_text exceeds the maximum of 65535 bytes");
        }
    }
}
