package backend.dto.coupon;

import backend.model.CouponDiscountType;
import backend.model.CouponStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CouponDTO {
    private String id;
    private String code;
    private CouponDiscountType discountType;
    private BigDecimal discountValue;
    private BigDecimal minOrderAmount;
    private BigDecimal maxDiscountAmount;
    private LocalDateTime startDate;
    private LocalDateTime endDate;
    private int usageLimit;
    @Schema(description = "Lượt trên đơn chưa hủy; checkout tăng, hủy hợp lệ giảm một lần, preview không thay đổi", accessMode = Schema.AccessMode.READ_ONLY)
    private int usedCount;
    @Schema(description = "Đã từng checkout thành công; giữ true sau hủy để không xóa cứng coupon có lịch sử", accessMode = Schema.AccessMode.READ_ONLY)
    private boolean hasBeenUsed;
    private CouponStatus status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
