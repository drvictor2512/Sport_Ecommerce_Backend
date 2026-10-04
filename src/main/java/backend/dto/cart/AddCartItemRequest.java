package backend.dto.cart;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

public record AddCartItemRequest(
        @NotBlank(message = "productId không được trống")
        @Size(max = 100, message = "productId tối đa 100 ký tự")
        @Pattern(regexp = "\\S+", message = "productId không được chứa khoảng trắng")
        @Schema(description = "ID từ catalog; không nhận giá hay userId") String productId,
        @NotNull(message = "quantity không được thiếu")
        @Min(value = 1, message = "quantity phải >= 1")
        @Max(value = 999, message = "quantity tối đa 999")
        @Schema(description = "Số lượng cộng thêm, không phải số lượng cuối cùng", example = "2") Integer quantity
) {}
