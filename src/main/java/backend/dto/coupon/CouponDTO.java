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
    @Schema(description = "Lượt đã dùng do server quản lý; preview không tăng bộ đếm", accessMode = Schema.AccessMode.READ_ONLY)
    private int usedCount;
    private CouponStatus status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
