package backend.dto.product;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProductRequest {
    private String categoryId;
    private String name;
    private String description;
    private String brand;
    private BigDecimal price;
    private int stockQuantity;
    private MultipartFile image;
    private String status;
}
