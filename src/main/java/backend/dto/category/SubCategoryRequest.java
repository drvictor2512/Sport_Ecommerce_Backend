package backend.dto.category;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SubCategoryRequest {
    private String id;
    private String name;

    public SubCategoryRequest(String name) {
        this.name = name;
    }
}
