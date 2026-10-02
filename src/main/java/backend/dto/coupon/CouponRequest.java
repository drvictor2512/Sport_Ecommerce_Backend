package backend.dto.coupon;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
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
    private String code;
    @NotBlank(message = "Loại giảm giá không được để trống")
    private String discountType;
    @NotNull(message = "Giá trị giảm không được để trống")
    @Positive(message = "Giá trị giảm phải lớn hơn 0")
    private BigDecimal discountValue;
    @PositiveOrZero(message = "Giá trị đơn hàng tối thiểu không được âm")
    private BigDecimal minOrderAmount;
    @Positive(message = "Mức giảm tối đa phải lớn hơn 0")
    private BigDecimal maxDiscountAmount;
    @NotNull(message = "Ngày bắt đầu không được để trống")
    private LocalDateTime startDate;
    @NotNull(message = "Ngày kết thúc không được để trống")
    private LocalDateTime endDate;
    @NotNull(message = "Giới hạn sử dụng không được để trống")
    @PositiveOrZero(message = "Giới hạn sử dụng không được âm")
    private Integer usageLimit;
    @NotBlank(message = "Trạng thái mã giảm giá không được để trống")
    private String status;

    @AssertTrue(message = "Ngày bắt đầu không được sau ngày kết thúc")
    @JsonIgnore
    public boolean isDateRangeValid() {
        // Missing dates are reported by @NotNull rather than dereferenced here.
        return startDate == null || endDate == null || !startDate.isAfter(endDate);
    }
}
