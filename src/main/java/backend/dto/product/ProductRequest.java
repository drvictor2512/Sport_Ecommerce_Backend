package backend.dto.product;

import backend.model.ProductStatus;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProductRequest {

    private String subCategoryId;

    private String name;

    private String description;

    private String brand;

    private BigDecimal price;

    private int stockQuantity;

    private List<MultipartFile> images;

    private ProductStatus status;
}
