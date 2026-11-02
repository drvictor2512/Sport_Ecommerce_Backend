package backend.dto.review;

import java.time.Instant;

/** No order ID, user ID, moderation metadata or version is exposed in public responses. */
public record PublicReviewDTO(String id, int rating, String comment, boolean verifiedPurchase,
                              Instant createdAt, Instant updatedAt, String authorName) {}
