package backend.dto.product;

import backend.model.ProductStatus;
import lombok.Getter;
import lombok.Setter;

/** Only the ADMIN endpoint binds these extra filters. */
@Getter
@Setter
public class AdminProductSearchRequest extends ProductSearchRequest {
    private ProductStatus status;
    // Keep B1's default: management can see all states, including deleted documents.
    private boolean includeDeleted = true;
}
