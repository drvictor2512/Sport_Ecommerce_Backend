package backend.controller;

import backend.dto.dashboard.*;
import backend.dto.user.ApiResponse;
import backend.service.DashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/dashboard")
@Tag(name = "Admin Dashboard", description = "Thống kê vận hành COD & VNPay; ADMIN, không phải kế toán hay đối soát vận chuyển")
@SecurityRequirement(name = "bearerAuth")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Thành công")
public class AdminDashboardController {
    private final DashboardService dashboard;
    public AdminDashboardController(DashboardService dashboard) { this.dashboard = dashboard; }

    @GetMapping
    @Operation(summary = "Tổng quan và thống kê ngày UTC", description = "Khoảng [from,to), mặc định 30 ngày gồm hôm nay UTC, tối đa 366 ngày. Đơn COD & VNPay (VND) schemaVersion=1. Số đơn mới theo createdAt và trạng thái hiện tại, không phải lịch sử trạng thái tại cuối kỳ. Doanh thu chỉ COMPLETED/PAID, theo event COMPLETED duy nhất trong history (không dùng createdAt/updatedAt); tách tiền hàng, discount, tiền hàng sau giảm, ship và tổng thu. Điền 0 cho ngày trống, không trả order/user/recipient. Các truy vấn cùng read-only snapshot transaction, cần replica set/sharded cluster. Dữ liệu completion không xác định khiến 409 thay vì đoán hoặc báo 0; query timeout/DB lỗi trả 503. Không backfill DB hoặc tính lợi nhuận/tiền đã đối soát với hãng vận chuyển.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Dữ liệu đơn hàng cần đối soát trước khi thống kê")
    public ApiResponse<DashboardDTO> get(@ParameterObject @Valid @ModelAttribute DashboardRequest request) {
        return ApiResponse.success(dashboard.get(request), "Lấy thống kê quản trị thành công");
    }
}
