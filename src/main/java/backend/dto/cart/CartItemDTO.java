package backend.dto.cart;

import backend.model.CartItemAvailability;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

public record CartItemDTO(
        String productId,
        int quantity,
        @Schema(types = {"string", "null"}, description = "null khi sản phẩm không còn hiển thị công khai") String productName,
        @Schema(types = {"string", "null"}, description = "Ảnh công khai đầu tiên; null nếu không có ảnh hoặc item UNAVAILABLE") String imageUrl,
        @Schema(types = {"number", "null"}, description = "Giá hiện tại từ catalog, không phải giá đã khóa cho đơn hàng; null nếu item UNAVAILABLE") BigDecimal unitPrice,
        @Schema(types = {"number", "null"}, description = "unitPrice * quantity; null khi không xác định được giá") BigDecimal subtotal,
        @Schema(types = {"integer", "null"}, description = "Tồn kho hiện tại, không phải tồn kho giữ riêng cho giỏ; null nếu item UNAVAILABLE") Integer stockQuantity,
        CartItemAvailability availability,
        @Schema(types = {"string", "null"}, description = "Cảnh báo tình trạng item; null khi AVAILABLE") String message
) {}
