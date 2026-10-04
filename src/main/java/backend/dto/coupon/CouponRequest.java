package backend.dto.coupon;

import backend.model.CouponDiscountType;
import backend.model.CouponStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CouponRequest {
    @NotBlank(message = "Mã giảm giá không được để trống")
    @Size(max = 64, message = "Mã giảm giá tối đa 64 ký tự")
    @Schema(description = "Trim và chuẩn hóa chữ hoa; duy nhất không phân biệt hoa/thường", example = "SPORT10")
    private String code;
    @NotNull(message = "Loại giảm giá không được để trống")
    @Schema(description = "PERCENT giảm theo %, FIXED giảm số tiền cố định", example = "PERCENT")
    private CouponDiscountType discountType;
    @NotNull(message = "Giá trị giảm không được để trống")
    @Positive(message = "Giá trị giảm phải lớn hơn 0")
    @Digits(integer = 15, fraction = 4, message = "Giá trị giảm tối đa 15 chữ số nguyên và 4 chữ số thập phân")
    @Schema(description = "PERCENT: > 0 và <= 100; FIXED: số tiền > 0", example = "10")
    private BigDecimal discountValue;
    @PositiveOrZero(message = "Giá trị đơn hàng tối thiểu không được âm")
    @Digits(integer = 15, fraction = 4, message = "Giá trị đơn tối thiểu tối đa 15 chữ số nguyên và 4 chữ số thập phân")
    @Schema(description = "Bỏ qua/null tương đương 0", example = "200000")
    private BigDecimal minOrderAmount;
    @Positive(message = "Mức giảm tối đa phải lớn hơn 0")
    @Digits(integer = 15, fraction = 4, message = "Mức giảm tối đa tối đa 15 chữ số nguyên và 4 chữ số thập phân")
    @Schema(description = "Bắt buộc với PERCENT, tùy chọn với FIXED; nếu có phải > 0", example = "50000")
    private BigDecimal maxDiscountAmount;
    @NotNull(message = "Ngày bắt đầu không được để trống")
    @Schema(description = "UTC, ISO LocalDateTime không hậu tố Z/offset; phải trước endDate", example = "2026-10-01T00:00:00")
    private LocalDateTime startDate;
    @NotNull(message = "Ngày kết thúc không được để trống")
    @Schema(description = "UTC, ISO LocalDateTime không hậu tố Z/offset; bao gồm thời điểm này khi áp dụng", example = "2026-12-31T23:59:59")
    private LocalDateTime endDate;
    @NotNull(message = "Giới hạn sử dụng không được để trống")
    @PositiveOrZero(message = "Giới hạn sử dụng không được âm")
    @Schema(description = "0 = không giới hạn; hữu hạn không được thấp hơn usedCount khi cập nhật", example = "100")
    private Integer usageLimit;
    @NotNull(message = "Trạng thái mã giảm giá không được để trống")
    @Schema(description = "INACTIVE ngừng áp dụng, giữ lịch sử", example = "ACTIVE")
    private CouponStatus status;

    @AssertTrue(message = "Ngày bắt đầu phải trước ngày kết thúc")
    @JsonIgnore
    @Schema(hidden = true)
    public boolean isDateRangeValid() {
        return startDate == null || endDate == null || startDate.isBefore(endDate);
    }

    @AssertTrue(message = "Coupon PERCENT phải có giá trị không quá 100 và mức giảm tối đa")
    @JsonIgnore
    @Schema(hidden = true)
    public boolean isPercentPolicyValid() {
        if (discountType != CouponDiscountType.PERCENT) return true;
        return discountValue != null && discountValue.compareTo(BigDecimal.valueOf(100)) <= 0
                && maxDiscountAmount != null;
    }
}
