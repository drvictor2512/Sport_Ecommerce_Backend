package backend.dto.product;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductDTO {
    private String id;
    private String categoryId;
    private String name;
    private String description;
    private String brand;
    private BigDecimal price;
    private int stockQuantity;
    private String imageUrl;
    private String status;
    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
