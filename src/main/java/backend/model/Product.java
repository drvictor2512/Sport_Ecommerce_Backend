package backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "products")
public class Product {

    @Id
    private String id;

    private String subCategoryId;

    private String name;
    private String description;
    private String brand;

    // Internal search metadata, never included in ProductDTO; no separate vector collection.
    @lombok.ToString.Exclude
    private List<Double> embedding;
    private String embeddingContentHash;
    private String embeddingModel;

    @org.springframework.data.mongodb.core.mapping.Field(targetType = org.springframework.data.mongodb.core.mapping.FieldType.DECIMAL128)
    private BigDecimal price;
    private int stockQuantity;

    private List<String> imageUrls;
    private List<String> imagePublicIds;
    @org.springframework.data.annotation.Version
    private Long version;
    private ProductStatus status;

    // Null (or absent in legacy documents) means not deleted.
    private LocalDateTime deletedAt;
    // Latest lifecycle operations survive restore; this is not an append-only audit log.
    private LocalDateTime lastDeletedAt;
    private String lastDeletedBy;
    private LocalDateTime lastRestoredAt;
    private String lastRestoredBy;

    @org.springframework.data.annotation.CreatedDate
    private LocalDateTime createdAt;
    @org.springframework.data.annotation.LastModifiedDate
    private LocalDateTime updatedAt;
}
