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
@Tag(name = "Admin Orders", description = "ADMIN quản lý COD/VNPay; online chỉ giao hàng sau PAID, không hủy/refund. Cập nhật trạng thái trong transaction; gửi lại trạng thái hiện tại không thay đổi dữ liệu.")
@SecurityRequirement(name = "bearerAuth")
public class AdminOrderController {
    private final OrderService orders;
    public AdminOrderController(OrderService orders) { this.orders = orders; }
    @GetMapping
    @Operation(summary = "ADMIN: danh sách đơn", description = "Page từ 0, size 1–100, lọc status; COD/VNPay schema mới.")
    public ApiResponse<PageResponse<OrderDTO>> list(@Valid @ModelAttribute OrderSearchRequest request, Authentication auth) {
        return ApiResponse.success(orders.list(auth.getName(), true, request), "Lấy danh sách đơn thành công");
    }
    @PutMapping("/{id}/status")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Đơn không tồn tại")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Transition không hợp lệ hoặc không thể hoàn tài nguyên")
    @Operation(summary = "ADMIN: chuyển trạng thái đơn", description = "PENDING → CONFIRMED → SHIPPING → COMPLETED. COD hủy chỉ PENDING/CONFIRMED, COMPLETED ghi nhận đã thu tiền (ADMIN phải xác minh). VNPay chỉ chuyển trạng thái khi PAID qua IPN, không cho ADMIN tự đánh dấu trả tiền hoặc hủy/refund. Không chuyển ngược/hủy SHIPPING/COMPLETED. Gửi lại cùng trạng thái hiện tại không thay đổi dữ liệu.")
    public ApiResponse<OrderDTO> status(@PathVariable String id, @Valid @RequestBody OrderStatusRequest request, Authentication auth) {
        return ApiResponse.success(orders.changeStatus(auth.getName(), id, request.status(), true), "Đã cập nhật trạng thái đơn");
    }
}
