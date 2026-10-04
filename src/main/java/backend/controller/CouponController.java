package backend.controller;

import backend.dto.coupon.CouponPreviewDTO;
import backend.dto.coupon.CouponPreviewRequest;
import backend.dto.user.ApiResponse;
import backend.service.CouponService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Coupon operations available to authenticated customers. */
@RestController
@RequestMapping("/api/coupons")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Thành công")
@Tag(name = "Coupons", description = "Tính thử coupon cho người dùng đã đăng nhập")
@SecurityRequirement(name = "bearerAuth")
public class CouponController {
    private final CouponService couponService;

    public CouponController(CouponService couponService) {
        this.couponService = couponService;
    }

    @PostMapping("/preview")
    @Operation(summary = "Tính thử coupon", description = """
            orderAmount là tạm tính do client gửi, chỉ dùng tham khảo. Không tăng usedCount, không giữ lượt dùng;
            checkout sau này phải tính lại từ giỏ hàng phía server. Code được trim và chuẩn hóa chữ hoa.
            Chỉ áp dụng ACTIVE, trong khoảng startDate..endDate (bao gồm hai mốc, UTC), đủ giá trị đơn tối thiểu
            và còn quota; usageLimit=0 nghĩa là không giới hạn. PERCENT bắt buộc có maxDiscountAmount.
            Giảm không vượt tạm tính/mức trần; kết quả 4 chữ số thập phân, HALF_UP cho phép tính và làm tròn
            xuống giới hạn legacy nếu cần. Dữ liệu coupon sai cũng bị từ chối bằng 422.
            """)
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Coupon không tồn tại, không còn áp dụng, dữ liệu chính sách sai hoặc đơn chưa đạt giá trị tối thiểu")
    public ResponseEntity<ApiResponse<CouponPreviewDTO>> preview(@Valid @RequestBody CouponPreviewRequest request) {
        return ResponseEntity.ok(ApiResponse.success(couponService.preview(request),
                "Tính thử mã giảm giá thành công"));
    }
}
