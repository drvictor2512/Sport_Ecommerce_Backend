package backend.dto.category;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SubCategoryRequest {
    private String id;
    @NotBlank(message = "Tên danh mục con không được để trống")
    private String name;

    public SubCategoryRequest(String name) {
        this.name = name;
    }
}
