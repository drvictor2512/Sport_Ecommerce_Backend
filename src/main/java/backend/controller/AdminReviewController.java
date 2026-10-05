package backend.controller;

import backend.dto.common.PageResponse;
import backend.dto.review.*;
import backend.dto.user.ApiResponse;
import backend.service.ReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/reviews")
@Tag(name = "Admin Reviews", description = "ADMIN kiểm duyệt hide/unhide có audit nguyên tử; không chỉnh rating/comment, không viết thay người mua hoặc khôi phục review khách đã xóa")
@SecurityRequirement(name = "bearerAuth")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Thành công")
public class AdminReviewController {
    private final ReviewService reviews;
    public AdminReviewController(ReviewService reviews) { this.reviews = reviews; }

    @GetMapping
    @Operation(summary = "Danh sách review quản trị", description = "Chỉ schema mới; mọi trạng thái, mặc định includeDeleted=true. Có filter status/rating, phân trang và audit ẩn gần nhất. Không diễn giải review legacy là đã xác thực mua.")
    public ApiResponse<PageResponse<ReviewDTO>> list(@ParameterObject @Valid @ModelAttribute AdminReviewSearchRequest request) {
        return ApiResponse.success(reviews.adminList(request), "Lấy danh sách đánh giá quản trị thành công");
    }

    @PostMapping("/{id}/hide")
    @Operation(summary = "Ẩn review vi phạm", description = "Bắt buộc version và lý do (không nhập PII/secret); actor/thời điểm do server lấy. Không sửa rating/comment. Thay đổi và audit cùng transaction. Hide lặp không ghi thêm audit; review đã xóa không được hide.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Review mới không tồn tại")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Version stale hoặc review đã xóa")
    public ApiResponse<ReviewDTO> hide(@PathVariable String id, @Valid @RequestBody HideReviewRequest request, Authentication auth) {
        return ApiResponse.success(reviews.hide(auth.getName(), id, request), "Đã ẩn đánh giá");
    }

    @PostMapping("/{id}/unhide")
    @Operation(summary = "Hiện lại review bị ẩn", description = "ADMIN, version và lý do bắt buộc. Chỉ HIDDEN chưa xóa chuyển VISIBLE; giữ lịch sử ẩn cũ và không đổi rating/comment hay quyền mua hàng. Review đã VISIBLE là no-op, không thêm audit. Không restore review khách đã xóa; catalog ẩn vẫn không công khai review. Cần MongoDB transaction như hide.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Review mới không tồn tại")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Version stale hoặc review đã xóa")
    public ApiResponse<ReviewDTO> unhide(@PathVariable String id, @Valid @RequestBody UnhideReviewRequest request, Authentication auth) {
        return ApiResponse.success(reviews.unhide(auth.getName(), id, request), "Đã hiện lại đánh giá");
    }
}
