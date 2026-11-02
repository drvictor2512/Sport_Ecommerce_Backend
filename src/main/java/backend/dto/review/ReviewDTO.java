package backend.dto.review;

import backend.model.Review;
import backend.model.ReviewStatus;
import java.time.Instant;

/** Only returned to the review owner or the ADMIN namespace. */
public record ReviewDTO(String id, String orderId, String productId, String userId, int rating, String comment,
        ReviewStatus status, Long version, Instant createdAt, Instant updatedAt,
        Instant deletedAt, String deletedBy, Instant lastHiddenAt, String lastHiddenBy, String hideReason,
        Instant lastUnhiddenAt, String lastUnhiddenBy, String unhideReason, String authorName) {
    public ReviewDTO(String id, String orderId, String productId, String userId, int rating, String comment,
            ReviewStatus status, Long version, Instant createdAt, Instant updatedAt,
            Instant deletedAt, String deletedBy, Instant lastHiddenAt, String lastHiddenBy, String hideReason,
            Instant lastUnhiddenAt, String lastUnhiddenBy, String unhideReason) {
        this(id, orderId, productId, userId, rating, comment, status, version, createdAt, updatedAt,
                deletedAt, deletedBy, lastHiddenAt, lastHiddenBy, hideReason, lastUnhiddenAt, lastUnhiddenBy, unhideReason, null);
    }
    public static ReviewDTO from(Review r) {
        return from(r, null);
    }

    public static ReviewDTO from(Review r, String authorName) {
        return new ReviewDTO(r.getId(), r.getOrderId(), r.getProductId(), r.getUserId(), r.getRating(), r.getComment(),
                r.getStatus(), r.getVersion(), r.getCreatedAt(), r.getUpdatedAt(), r.getDeletedAt(), r.getDeletedBy(),
                r.getLastHiddenAt(), r.getLastHiddenBy(), r.getHideReason(), r.getLastUnhiddenAt(),
                r.getLastUnhiddenBy(), r.getUnhideReason(), authorName);
    }
}
