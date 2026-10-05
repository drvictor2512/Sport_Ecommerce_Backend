package backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.MongoId;
import org.springframework.data.mongodb.core.mapping.FieldType;

import java.time.Instant;
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "reviews")
public class Review {

    @MongoId(FieldType.STRING)
    private String id;

    private String productId;
    private String userId;
    private String orderId;
    // Legacy linkage is retained, never interpreted as verified purchase by the new API.
    private String orderDetailId;
    private Integer schemaVersion;
    @Version private Long version;

    private int rating;
    private String comment;
    private ReviewStatus status;

    private Instant createdAt;
    private Instant updatedAt;
    private Instant deletedAt;
    private String deletedBy;
    private Instant lastHiddenAt;
    private String lastHiddenBy;
    private String hideReason;
    private Instant lastUnhiddenAt;
    private String lastUnhiddenBy;
    private String unhideReason;
}
