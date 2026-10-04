package backend.dto.product;

import backend.model.ProductStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

/** Only the ADMIN endpoint binds these extra filters. */
@Getter
@Setter
public class AdminProductSearchRequest extends ProductSearchRequest {
    @Schema(description = "Bỏ qua để lấy mọi trạng thái; độc lập với includeDeleted")
    private ProductStatus status;
    // Keep B1's default: management can see all states, including deleted documents.
    @Schema(description = "true gồm cả sản phẩm đã xóa mềm; false chỉ document chưa xóa", defaultValue = "true")
    private boolean includeDeleted = true;
}
