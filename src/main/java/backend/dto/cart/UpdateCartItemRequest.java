package backend.dto.cart;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

public record UpdateCartItemRequest(
        @NotNull(message = "quantity không được thiếu")
        @Min(value = 1, message = "quantity phải >= 1")
        @Max(value = 999, message = "quantity tối đa 999")
        @Schema(description = "Số lượng cuối cùng (1–999). Muốn xóa item dùng DELETE, không gửi 0.", example = "3") Integer quantity
) {}
