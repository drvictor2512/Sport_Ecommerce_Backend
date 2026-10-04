package backend.dto.coupon;

import backend.model.CouponDiscountType;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

/** Advisory calculation only; checkout must recalculate from the server-side cart. */
@Schema(description = "Kết quả tham khảo, không giữ lượt dùng hay xác nhận coupon cho checkout. Số tiền làm tròn đến 4 chữ số thập phân.")
public record CouponPreviewDTO(
        String code,
        CouponDiscountType discountType,
        BigDecimal orderAmount,
        @Schema(description = "Khoản giảm thực tế không vượt tạm tính/mức trần", example = "30000") BigDecimal discountAmount,
        @Schema(description = "orderAmount - discountAmount; luôn >= 0", example = "270000") BigDecimal payableAmount
) {}
