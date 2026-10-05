package backend.dto.cart;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

@Schema(description = "Giỏ theo JWT; không giữ kho. Giá/tình trạng được đọc lại từ catalog mỗi lần xem.")
public record CartDTO(
        List<CartItemDTO> items,
        int distinctItems,
        int totalQuantity,
        @Schema(types = {"number", "null"}, description = "Tổng tất cả subtotal, chưa coupon/phí ship; null nếu có item không xác định giá. Không âm thầm bỏ item lỗi khỏi tổng.") BigDecimal itemsTotal,
        @Schema(description = "Giỏ không rỗng và mọi item AVAILABLE tại thời điểm đọc. Chỉ là gợi ý; checkout vẫn phải kiểm tra lại.") boolean checkoutReady,
        @Schema(types = {"integer", "null"}, description = "Phiên bản để checkout; null nếu giỏ chưa được lưu") Long cartVersion
) {
    public CartDTO(List<CartItemDTO> items, int distinctItems, int totalQuantity, BigDecimal itemsTotal, boolean checkoutReady) {
        this(items, distinctItems, totalQuantity, itemsTotal, checkoutReady, null);
    }
}
