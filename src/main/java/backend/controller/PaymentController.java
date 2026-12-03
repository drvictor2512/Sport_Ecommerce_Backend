package backend.controller;

import backend.dto.order.CheckoutRequest;
import backend.dto.payment.*;
import backend.dto.user.ApiResponse;
import backend.service.PaymentService;
import io.swagger.v3.oas.annotations.*;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@Tag(name = "Payments", description = "VNPay Sandbox: một payment/link cho mỗi checkout; IPN đã xác minh mới ghi nhận PAID")
@SecurityRequirement(name = "bearerAuth")
public class PaymentController {
    private final PaymentService payments;
    public PaymentController(PaymentService payments) { this.payments = payments; }

    @PostMapping("/api/orders/checkout/vnpay")
    @Operation(summary = "Checkout toàn bộ giỏ bằng VNPay Sandbox", description = "Request giống COD; không nhận amount từ client. Payment/đơn/kho/coupon/clear giỏ cùng transaction. Key scoped endpoint; mới 201, replay cùng payload 200. Mở data.payment.paymentUrl trong trình duyệt. Link mặc định 10 phút (VNPAY_EXPIRATION_MINUTES). Đơn chưa thanh toán được tự hủy và hoàn kho/coupon sau khi link hết hạn thêm VNPAY_EXPIRY_GRACE_MINUTES (mặc định 10 phút) để chờ IPN sát giờ. Sau timeout gửi lại đúng key/payload. Một payment cho mỗi đơn, không đổi sang COD/không tạo link mới cho đơn cũ.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Đã tạo đơn PENDING/UNPAID và Payment PENDING")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Replay cùng đơn/payment; link có thể null khi đã hết hạn hoặc đã xử lý")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Key khác payload, giỏ thay đổi, thiếu kho")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Coupon không áp dụng")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "502", description = "Sandbox chưa được cấu hình hợp lệ")
    public ResponseEntity<ApiResponse<VnpayCheckoutDTO>> checkout(
            @Parameter(description = "1–100 ký tự ASCII chữ/số/._:-, nên dùng UUID", required = true)
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CheckoutRequest request,
            Authentication auth, HttpServletRequest http) {
        // Forwarded headers are untrusted with server.forward-headers-strategy=none.
        var result = payments.checkout(auth.getName(), key, request, http.getRemoteAddr());
        int code = result.replayed() ? 200 : 201;
        return ResponseEntity.status(code).cacheControl(CacheControl.noStore()).body(
                ApiResponse.success(result.checkout(), "Mở link VNPay Sandbox để thanh toán; kết quả server xác nhận qua IPN", code));
    }

    @GetMapping("/api/payments/{id}")
    @Operation(summary = "Xem trạng thái thanh toán của mình hoặc ADMIN", description = "404 khi không thuộc owner. PENDING/linkExpired không có nghĩa là đã thất bại; REQUIRES_RECONCILIATION giữ kho/coupon. REFUND_REQUIRED: tiền đến sau khi đã hoàn tài nguyên, không giao hàng; cần xử lý thủ công, chưa có API refund.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy hoặc không có quyền đọc")
    public ResponseEntity<ApiResponse<PaymentDTO>> get(@PathVariable String id, Authentication auth) {
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(payments.get(auth.getName(), id, admin), "Trạng thái thanh toán"));
    }
}
