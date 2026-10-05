package backend.controller;

import backend.dto.audit.AdminAuditSearchRequest;
import backend.dto.common.PageResponse;
import backend.dto.user.ApiResponse;
import backend.model.AdminAuditEvent;
import backend.service.AdminAuditService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/audit-events")
@Tag(name = "Admin Audit", description = "Lịch sử thao tác ADMIN; chỉ đọc, không sửa/xóa qua API")
@SecurityRequirement(name = "bearerAuth")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Thành công")
public class AdminAuditController {
    private final AdminAuditService audit;
    public AdminAuditController(AdminAuditService audit) { this.audit = audit; }

    @GetMapping
    @Operation(summary = "Tra cứu lịch sử ADMIN", description = "Filter action/actorId/resourceId chính xác, kết hợp AND. Phân trang occurredAt DESC/id ASC; thời gian UTC. Chỉ ghi các thay đổi đã commit kể từ E2, không backfill. Count và content đọc riêng; không phải snapshot. Không có endpoint sửa/xóa audit.")
    public ApiResponse<PageResponse<AdminAuditEvent>> list(@ParameterObject @Valid @ModelAttribute AdminAuditSearchRequest request) {
        return ApiResponse.success(audit.list(request), "Lấy lịch sử quản trị thành công");
    }
}
