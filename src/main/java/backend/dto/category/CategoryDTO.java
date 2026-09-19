package backend.dto.category;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CategoryDTO {
    private String id;

    private String name;

    private String description;

    private List<SubCategoryDTO> subCategories;


    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
