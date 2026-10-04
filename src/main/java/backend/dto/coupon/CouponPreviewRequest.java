package backend.dto.coupon;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

public record CouponPreviewRequest(
        @NotBlank(message = "Mã giảm giá không được để trống")
        @Size(max = 64, message = "Mã giảm giá tối đa 64 ký tự")
        @Schema(example = "SPORT10") String code,
        @NotNull(message = "Tạm tính đơn hàng không được để trống")
        @Positive(message = "Tạm tính đơn hàng phải lớn hơn 0")
        @Digits(integer = 15, fraction = 4, message = "Tạm tính tối đa 15 chữ số nguyên và 4 chữ số thập phân")
        @Schema(description = "Tạm tính do client gửi, chỉ tham khảo; không dùng làm số tiền checkout", example = "300000") BigDecimal orderAmount
) {}
