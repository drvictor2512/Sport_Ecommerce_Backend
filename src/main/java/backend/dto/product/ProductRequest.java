package backend.dto.product;

import backend.model.ProductStatus;
import backend.validation.NonEmptyFile;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Digits;
import jakarta.validation.groups.Default;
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

    // Create inherits common constraints and additionally requires images.
    public interface Create extends Default {}

    @NotBlank(message = "ID danh mục con không được để trống")
    @Size(max = 100, message = "ID danh mục con tối đa 100 ký tự")
    private String subCategoryId;

    @NotBlank(message = "Tên sản phẩm không được để trống")
    @Size(max = 120, message = "Tên sản phẩm tối đa 120 ký tự")
    private String name;

    @Size(max = 5000, message = "Mô tả sản phẩm tối đa 5000 ký tự")
    private String description;

    @Size(max = 80, message = "Hãng tối đa 80 ký tự")
    private String brand;

    @NotNull(message = "Giá sản phẩm không được để trống")
    @Positive(message = "Giá sản phẩm phải lớn hơn 0")
    @Digits(integer = 15, fraction = 4, message = "Giá tối đa 15 chữ số nguyên và 4 chữ số thập phân")
    private BigDecimal price;

    @NotNull(message = "Số lượng tồn kho không được để trống")
    @PositiveOrZero(message = "Số lượng tồn kho không được âm")
    private Integer stockQuantity;

    @NotEmpty(groups = Create.class, message = "Sản phẩm mới phải có ít nhất một ảnh")
    @Size(max = 6, message = "Chỉ cho phép tối đa 6 ảnh")
    private List<@NotNull(message = "Ảnh không được null") @NonEmptyFile MultipartFile> images;

    @NotNull(message = "Trạng thái sản phẩm không được để trống")
    private ProductStatus status;
}
