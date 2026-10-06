package backend.controller;

import backend.dto.common.PageResponse;
import backend.dto.order.*;
import backend.dto.user.ApiResponse;
import backend.service.OrderService;
import io.swagger.v3.oas.annotations.*;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
@Tag(name = "Orders", description = "Đơn COD/VNPay của user theo JWT, VND nguyên đồng; online chưa hỗ trợ khách hủy/refund")
@SecurityRequirement(name = "bearerAuth")
public class OrderController {
    private final OrderService orders;
    public OrderController(OrderService orders) { this.orders = orders; }

    @PostMapping("/checkout")
    @Operation(summary = "Checkout toàn bộ giỏ bằng COD", description = "cartVersion lấy từ GET /api/cart. Server tính tiền và snapshot, trừ kho/tiêu thụ coupon/làm trống giỏ trong một transaction. Không giữ kho trước checkout. Cùng key/payload trả đơn cũ 200; mới 201; cùng key/payload khác 409. Sau timeout/503, gửi lại đúng key/payload, không tạo key mới. Phí ship cấu hình server, coupon chỉ giảm tiền hàng.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Đã tạo đơn PENDING/UNPAID")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Replay đơn đã tạo bằng cùng key/payload")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Giỏ thay đổi, thiếu kho, giá không phải VND nguyên đồng hoặc key đã dùng với payload khác")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Coupon không áp dụng được")
    public ResponseEntity<ApiResponse<OrderDTO>> checkout(
            @Parameter(description = "Key duy nhất cho một ý định checkout, nên dùng UUID; 1–100 ký tự ASCII chữ/số/._:-", required = true)
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CheckoutRequest request, Authentication auth) {
        var result = orders.checkout(auth.getName(), key, request);
        int status = result.replayed() ? 200 : 201;
        return ResponseEntity.status(status).body(ApiResponse.success(result.order(), result.replayed() ? "Đơn đã được tạo trước đó" : "Đã tạo đơn COD", status));
    }
    @GetMapping
    @Operation(summary = "Danh sách đơn của mình", description = "Page từ 0, size 1–100; lọc status, mới nhất trước với ID phá hòa. Schema mới COD/VNPay; không lộ đơn user khác.")
    public ApiResponse<PageResponse<OrderDTO>> list(@Valid @ModelAttribute OrderSearchRequest request, Authentication auth) {
        return ApiResponse.success(orders.list(auth.getName(), false, request), "Lấy danh sách đơn thành công");
    }
    @GetMapping("/{id}")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Đơn không tồn tại hoặc không thuộc quyền đọc")
    @Operation(summary = "Xem đơn của mình hoặc ADMIN", description = "ID thiếu/đơn của người khác trả 404. Giá/coupon/người nhận là snapshot, không đọc lại catalog.")
    public ApiResponse<OrderDTO> get(@PathVariable String id, Authentication auth) {
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        return ApiResponse.success(orders.get(auth.getName(), id, admin), "Lấy đơn thành công");
    }
    @PostMapping("/{id}/cancel")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Đơn không tồn tại hoặc không thuộc owner")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Đơn không được hủy hoặc không thể hoàn tài nguyên; toàn bộ transaction rollback")
    @Operation(summary = "Hủy đơn COD của mình", description = "COD chỉ PENDING; hủy lặp trả đơn CANCELLED, không hoàn kho/coupon lần nữa. Không khôi phục giỏ. VNPay chưa hỗ trợ khách hủy/refund; thất bại đã xác minh qua IPN/QueryDR mới hoàn tài nguyên.")
    public ApiResponse<OrderDTO> cancel(@PathVariable String id, Authentication auth) {
        return ApiResponse.success(orders.cancel(auth.getName(), id, false), "Đã hủy đơn");
    }
}
