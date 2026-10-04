package backend.dto.category;

import jakarta.validation.constraints.NotBlank;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SubCategoryRequest {
    @Schema(description = "Tạo mới: không gửi. Cập nhật: gửi ID hiện có để giữ quan hệ khi đổi tên; ID phải thuộc danh mục cha.")
    private String id;
    @NotBlank(message = "Tên danh mục con không được để trống")
    @Schema(example = "Bóng thi đấu")
    private String name;

    public SubCategoryRequest(String name) {
        this.name = name;
    }
}
