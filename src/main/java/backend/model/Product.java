package backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.LocalDateTime;
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "products")
public class Product {

    @Id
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