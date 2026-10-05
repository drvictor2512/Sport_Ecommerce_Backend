package backend.controller;

import backend.dto.coupon.CouponDTO;
import backend.dto.coupon.CouponRequest;
import backend.dto.user.ApiResponse;
import backend.service.CouponService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import org.springframework.security.core.Authentication;

/** SecurityConfig requires ADMIN for every endpoint in this namespace. */
@RestController
@RequestMapping("/api/admin/coupons")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Thành công")
@Tag(name = "Admin Coupons", description = "Quản trị coupon; ADMIN, không tự tiêu thụ lượt dùng. Các ghi CRUD và audit cùng transaction, cần MongoDB replica set/sharded cluster; không có fallback ghi từng phần.")
@SecurityRequirement(name = "bearerAuth")
public class AdminCouponController {
    private final CouponService couponService;

    public AdminCouponController(CouponService couponService) {
        this.couponService = couponService;
    }

    @PostMapping
    @Operation(summary = "Tạo coupon", description = "Code duy nhất sau trim/chữ hoa. usedCount do hệ thống tạo bằng 0, không nhận từ client.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Đã tạo coupon")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Code đã tồn tại")
    public ResponseEntity<ApiResponse<CouponDTO>> create(@Valid @RequestBody CouponRequest request, Authentication authentication) {
        return ResponseEntity.status(201).body(ApiResponse.success(couponService.createCoupon(request, authentication.getName()),
                "Thêm mã giảm giá thành công", 201));
    }

    @GetMapping
    @Operation(summary = "Danh sách coupon quản trị", description = "Gồm mọi trạng thái, kể cả hết hạn và hết lượt. Hiện trả List, chưa phân trang.")
    public ResponseEntity<ApiResponse<List<CouponDTO>>> getAll() {
        return ResponseEntity.ok(ApiResponse.success(couponService.getAllCoupons(),
                "Lấy danh sách mã giảm giá quản trị thành công"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Chi tiết coupon theo ID")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy coupon")
    public ResponseEntity<ApiResponse<CouponDTO>> getById(@PathVariable String id) {
        return ResponseEntity.ok(ApiResponse.success(couponService.getCouponById(id),
                "Lấy thông tin mã giảm giá quản trị thành công"));
    }

    @GetMapping("/code/{code}")
    @Operation(summary = "Chi tiết coupon theo code", description = "Code được trim/chuẩn hóa chữ hoa; không kiểm tra điều kiện áp dụng như preview.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Code không hợp lệ")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy coupon")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Dữ liệu legacy có nhiều code trùng")
    public ResponseEntity<ApiResponse<CouponDTO>> getByCode(@PathVariable String code) {
        return ResponseEntity.ok(ApiResponse.success(couponService.getCouponByCode(code),
                "Lấy mã giảm giá quản trị thành công"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Cập nhật coupon", description = "Gửi đủ field bắt buộc. Giữ nguyên usedCount; usageLimit hữu hạn không được thấp hơn usedCount. Chuyển INACTIVE để ngừng mã đã dùng.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy coupon")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Trùng code, hạ giới hạn dưới lượt đã dùng hoặc có cập nhật đồng thời")
    public ResponseEntity<ApiResponse<CouponDTO>> update(@PathVariable String id,
                                                         @Valid @RequestBody CouponRequest request, Authentication authentication) {
        return ResponseEntity.ok(ApiResponse.success(couponService.updateCoupon(id, request, authentication.getName()),
                "Cập nhật mã giảm giá thành công"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Xóa coupon chưa sử dụng", description = "Chỉ xóa khi usedCount=0 và hasBeenUsed không true; mã đã từng dùng vẫn giữ sau khi đơn bị hủy. CAS version và audit cùng transaction. Mã có lịch sử cần chuyển INACTIVE, không xóa.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy coupon")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Coupon đã được sử dụng hoặc có cập nhật đồng thời")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable String id, Authentication authentication) {
        couponService.deleteCoupon(id, authentication.getName());
        return ResponseEntity.ok(ApiResponse.success(null, "Xóa mã giảm giá thành công"));
    }
}
