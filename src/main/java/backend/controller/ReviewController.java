package backend.controller;

import backend.dto.common.PageResponse;
import backend.dto.review.*;
import backend.dto.user.ApiResponse;
import backend.service.ReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@Tag(name = "Reviews", description = "Đánh giá đã mua: một review/đơn/sản phẩm; đọc công khai không lộ owner hoặc đơn")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Thành công")
public class ReviewController {
    private final ReviewService reviews;
    public ReviewController(ReviewService reviews) { this.reviews = reviews; }

    @PostMapping("/api/orders/{orderId}/products/{productId}/review")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Đánh giá sản phẩm đã mua", description = "Chỉ chủ đơn COD schemaVersion=1 COMPLETED/PAID; productId phải khớp snapshot chính xác. ADMIN không được viết thay người mua. Review hiển thị ngay; mua lại ở đơn khác được review mới. Review ẩn/xóa vẫn giữ lượt, không tạo lại. Không yêu cầu sản phẩm hiện còn mở bán. Sau timeout/503, kiểm tra GET /api/reviews/me trước khi gửi lại.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Đã tạo review VISIBLE")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Đơn/sản phẩm không tồn tại hoặc không thuộc owner")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Đơn chưa COMPLETED/PAID hoặc đã review, kể cả ẩn/xóa")
    public ResponseEntity<ApiResponse<ReviewDTO>> create(@PathVariable String orderId, @PathVariable String productId,
            @Valid @RequestBody CreateReviewRequest request, Authentication auth) {
        return ResponseEntity.status(201).body(ApiResponse.success(reviews.create(auth.getName(), orderId, productId, request), "Đã tạo đánh giá", 201));
    }

    @GetMapping("/api/products/{productId}/reviews")
    @Operation(summary = "Danh sách review công khai", description = "Chỉ review mới VISIBLE chưa xóa; sản phẩm phải đang hiển thị trong catalog. Page từ 0, size 1–100, lọc rating 1–5, sort createdAt DESC/id ASC. Không lộ userId/orderId/audit/version; verifiedPurchase luôn true. Count/find đọc riêng, không phải snapshot một trang.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Sản phẩm thiếu, INACTIVE hoặc đã xóa")
    public ApiResponse<PageResponse<PublicReviewDTO>> list(@PathVariable String productId,
            @ParameterObject @Valid @ModelAttribute ReviewSearchRequest request) {
        return ApiResponse.success(reviews.publicList(productId, request), "Lấy đánh giá thành công");
    }

    @GetMapping("/api/products/{productId}/reviews/summary")
    @Operation(summary = "Thống kê điểm đánh giá", description = "Aggregation chỉ tính review VISIBLE chưa xóa, không áp dụng rating filter. Trung bình HALF_UP 2 chữ số; không có review thì count=0, averageRating=null và số lượng từng sao=0. Sản phẩm phải còn hiển thị; summary và list là hai lần đọc độc lập.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Sản phẩm không hiển thị")
    public ApiResponse<ReviewSummaryDTO> summary(@PathVariable String productId) {
        return ApiResponse.success(reviews.summary(productId), "Lấy thống kê đánh giá thành công");
    }

    @GetMapping("/api/reviews/me")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Danh sách review của mình", description = "Owner từ JWT, kể cả ADMIN cũng chỉ xem review của mình trong namespace này. Gồm review ẩn/xóa để giữ lịch sử/lượt; có version để sửa/xóa.")
    public ApiResponse<PageResponse<ReviewDTO>> mine(@ParameterObject @Valid @ModelAttribute ReviewSearchRequest request, Authentication auth) {
        return ApiResponse.success(reviews.mine(auth.getName(), request), "Lấy đánh giá của bạn thành công");
    }

    @GetMapping("/api/reviews/{id}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Chi tiết review của mình")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tồn tại hoặc không thuộc owner")
    public ApiResponse<ReviewDTO> get(@PathVariable String id, Authentication auth) {
        return ApiResponse.success(reviews.getMine(auth.getName(), id), "Lấy đánh giá thành công");
    }

    @PutMapping("/api/reviews/{id}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Sửa review của mình", description = "Thay rating/comment, phải gửi version đã đọc. Không đổi linkage/status/audit. Sửa review HIDDEN vẫn HIDDEN; không sửa review đã xóa. Không tự retry lỗi ghi chưa rõ kết quả.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tồn tại hoặc không thuộc owner")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Version stale hoặc review đã xóa")
    public ApiResponse<ReviewDTO> update(@PathVariable String id, @Valid @RequestBody UpdateReviewRequest request, Authentication auth) {
        return ApiResponse.success(reviews.update(auth.getName(), id, request), "Đã cập nhật đánh giá");
    }

    @DeleteMapping("/api/reviews/{id}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Xóa mềm review của mình", description = "version query bắt buộc, không âm. Giữ tombstone và lượt review; không tạo lại/khôi phục ở E1. Gọi lặp sau xóa không ghi lại actor/timestamp dù dùng version trước xóa.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Thiếu/sai version")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tồn tại hoặc không thuộc owner")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Có cập nhật đồng thời")
    public ApiResponse<Void> delete(@PathVariable String id,
            @Parameter(description = "Version từ GET review của mình", required = true) @RequestParam Long version, Authentication auth) {
        reviews.delete(auth.getName(), id, version);
        return ApiResponse.success(null, "Đã xóa đánh giá");
    }
}
