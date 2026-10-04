package backend.dto.product;

import backend.model.ProductStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductDTO {

    private String id;

    private String subCategoryId;

    private String name;

    private String description;

    private String brand;

    private BigDecimal price;

    private int stockQuantity;

    private List<String> imageUrls;

    private ProductStatus status;

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private LocalDateTime deletedAt;

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private ProductLifecycleAuditDTO lifecycleAudit;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
