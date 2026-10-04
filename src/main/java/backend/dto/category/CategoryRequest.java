package backend.dto.category;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CategoryRequest {

    @NotBlank(message = "Tên danh mục không được để trống")
    @Schema(example = "Bóng đá")
    private String name;

    private String description;

    @Schema(description = "Tạo: bỏ qua để tạo danh sách rỗng. Cập nhật: bỏ qua/null giữ nguyên; danh sách gửi lên thay thế toàn bộ, [] yêu cầu xóa hết nếu không còn sản phẩm tham chiếu.")
    private List<@NotNull(message = "Danh mục con không được null") @Valid SubCategoryRequest> subCategories;
}
