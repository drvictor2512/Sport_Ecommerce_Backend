package backend.controller;

import backend.dto.user.ApiResponse;
import backend.model.MediaCleanupTask;
import backend.service.MediaCleanupService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/admin/media-cleanup")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Thành công")
@Tag(name = "Admin Media", description = "Đối soát và dọn ảnh do hệ thống quản lý; ADMIN")
@SecurityRequirement(name = "bearerAuth")
public class MediaCleanupController {
    private final MediaCleanupService cleanup;
    public MediaCleanupController(MediaCleanupService cleanup) { this.cleanup = cleanup; }
    @GetMapping
    @Operation(summary = "Tác vụ dọn ảnh chưa hoàn thành", description = "Trả tối đa 50 tác vụ, không nhận thông số phân trang.")
    public ApiResponse<List<MediaCleanupTask>> pending() { return ApiResponse.success(cleanup.pending(), "Tác vụ cleanup đang chờ"); }
    @PostMapping("/{id}/execute")
    @Operation(summary = "Thực thi dọn ảnh", description = "Xóa ảnh Cloudinary: cần MEDIA_CLEANUP_ENABLED=true, ảnh trong namespace quản lý và không được product/user tham chiếu. Tác vụ hoàn thành gọi lại không xóa thêm.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy tác vụ")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Cleanup tắt, ảnh ngoài namespace hoặc vẫn được tham chiếu")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "502", description = "Dịch vụ ảnh không khả dụng")
    public ApiResponse<Void> execute(@PathVariable String id) {
        cleanup.execute(id);
        return ApiResponse.success(null, "Cleanup hoàn tất");
    }
}
