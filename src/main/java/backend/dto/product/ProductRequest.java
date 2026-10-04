package backend.dto.product;

import backend.model.ProductStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.ArraySchema;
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
    @Schema(description = "ID danh mục con có sẵn trong response category", example = "7edc0d3c-e277-4486-b646-ec1f301cf14b")
    private String subCategoryId;

    @NotBlank(message = "Tên sản phẩm không được để trống")
    @Size(max = 120, message = "Tên sản phẩm tối đa 120 ký tự")
    @Schema(example = "Bóng đá số 5")
    private String name;

    @Size(max = 5000, message = "Mô tả sản phẩm tối đa 5000 ký tự")
    private String description;

    @Size(max = 80, message = "Hãng tối đa 80 ký tự")
    @Schema(example = "Nike")
    private String brand;

    @NotNull(message = "Giá sản phẩm không được để trống")
    @Positive(message = "Giá sản phẩm phải lớn hơn 0")
    @Digits(integer = 15, fraction = 4, message = "Giá tối đa 15 chữ số nguyên và 4 chữ số thập phân")
    @Schema(description = "Giá > 0, tối đa 15 chữ số nguyên và 4 chữ số thập phân", example = "350000")
    private BigDecimal price;

    @NotNull(message = "Số lượng tồn kho không được để trống")
    @PositiveOrZero(message = "Số lượng tồn kho không được âm")
    @Schema(example = "20")
    private Integer stockQuantity;

    @NotEmpty(groups = Create.class, message = "Sản phẩm mới phải có ít nhất một ảnh")
    @Size(max = 6, message = "Chỉ cho phép tối đa 6 ảnh")
    @ArraySchema(arraySchema = @Schema(description = "Tạo mới: 1–6 ảnh. Cập nhật: bỏ qua để giữ ảnh; gửi mới để thay toàn bộ. PNG/JPEG, tối đa 2MB/file, 6MB/request."),
            schema = @Schema(type = "string", format = "binary"), maxItems = 6)
    private List<@NotNull(message = "Ảnh không được null") @NonEmptyFile MultipartFile> images;

    @NotNull(message = "Trạng thái sản phẩm không được để trống")
    @Schema(description = "Trạng thái bán hàng, không phải trạng thái xóa mềm", example = "ACTIVE")
    private ProductStatus status;
}
