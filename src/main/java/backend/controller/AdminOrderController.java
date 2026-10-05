package backend.controller;

import backend.dto.common.PageResponse;
import backend.dto.order.*;
import backend.dto.user.ApiResponse;
import backend.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/orders")
@Tag(name = "Admin Orders", description = "ADMIN quản lý COD; chuyển trạng thái hợp lệ, không xóa đơn. Trạng thái/kho/coupon/audit cùng transaction; lặp trạng thái không ghi thêm audit.")
@SecurityRequirement(name = "bearerAuth")
public class AdminOrderController {
    private final OrderService orders;
    public AdminOrderController(OrderService orders) { this.orders = orders; }
    @GetMapping
    @Operation(summary = "ADMIN: danh sách đơn", description = "Page từ 0, size 1–100, lọc status; chỉ COD schema mới.")
    public ApiResponse<PageResponse<OrderDTO>> list(@Valid @ModelAttribute OrderSearchRequest request, Authentication auth) {
        return ApiResponse.success(orders.list(auth.getName(), true, request), "Lấy danh sách đơn thành công");
    }
    @PutMapping("/{id}/status")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Đơn không tồn tại")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Transition không hợp lệ hoặc không thể hoàn tài nguyên")
    @Operation(summary = "ADMIN: chuyển trạng thái đơn", description = "PENDING → CONFIRMED → SHIPPING → COMPLETED. Hủy chỉ PENDING/CONFIRMED và hoàn kho/coupon đúng một lần. COMPLETED ghi nhận COD đã thu tiền (PAID); ADMIN cần xác minh giao hàng/thu tiền trước khi gọi. Không tự chuyển ngược hoặc hủy SHIPPING/COMPLETED. Gửi lại cùng trạng thái hiện tại không ghi thêm.")
    public ApiResponse<OrderDTO> status(@PathVariable String id, @Valid @RequestBody OrderStatusRequest request, Authentication auth) {
        return ApiResponse.success(orders.changeStatus(auth.getName(), id, request.status(), true), "Đã cập nhật trạng thái đơn");
    }
}
