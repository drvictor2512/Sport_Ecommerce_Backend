package backend.controller;

import backend.dto.payment.*;
import backend.dto.user.ApiResponse;
import backend.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.*;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payments/vnpay")
@Tag(name = "VNPay Callbacks", description = "Public chỉ hai GET callback; xác thực bằng checksum VNPay, không bằng JWT")
public class VnpayCallbackController {
    private final PaymentService payments;
    public VnpayCallbackController(PaymentService payments) { this.payments = payments; }

    @GetMapping("/ipn")
    @Operation(summary = "VNPay: callback IPN server-to-server", description = "Đăng ký URL HTTPS public với VNPay. Xác minh HMAC-SHA512 trước DB; kiểm tra merchant/ref/amount/VND, chống trùng provider transaction. HTTP 200, JSON riêng RspCode/Message: 00 ghi nhận, 02 đã xử lý, 01 không tìm thấy, 04 sai amount, 97 sai chữ ký, 99 lỗi cần retry. Success đến muộn vẫn xử lý; success sau FAILED ghi REFUND_REQUIRED, không tái giữ kho/giao hàng. Không gọi bằng client để tự xác nhận trả tiền.")
    public ResponseEntity<VnpayIpnResponse> ipn(@RequestParam MultiValueMap<String, String> parameters) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(payments.ipn(parameters));
    }

    @GetMapping("/return")
    @Operation(summary = "VNPay: kết quả chuyển hướng trình duyệt (chỉ đọc)", description = "Dùng URL này làm VNPAY_RETURN_URL khi chưa có frontend. Chỉ kiểm tra chữ ký và trả kết quả tham khảo; tuyệt đối không cập nhật DB/PAID/hoàn kho. Đăng nhập và GET /api/payments/{id} để biết trạng thái server.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Chữ ký hoặc tham số không hợp lệ")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "502", description = "VNPay chưa cấu hình hợp lệ")
    public ResponseEntity<ApiResponse<VnpayReturnDTO>> browserReturn(@RequestParam MultiValueMap<String, String> parameters) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(payments.browserReturn(parameters), "Kết quả trình duyệt chỉ để tham khảo"));
    }
}
