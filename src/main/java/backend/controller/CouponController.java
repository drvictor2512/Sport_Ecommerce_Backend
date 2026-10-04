package backend.controller;

import backend.dto.coupon.CouponDTO;
import backend.dto.coupon.CouponRequest;
import backend.dto.user.ApiResponse;
import backend.service.CouponService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/coupons")
public class CouponController {

    @Autowired
    private CouponService couponService;

    @PostMapping
    public ResponseEntity<ApiResponse<CouponDTO>> createCoupon(@Valid @RequestBody CouponRequest request) {
        CouponDTO coupon = couponService.createCoupon(request);

        return ResponseEntity.status(201).body(
                ApiResponse.success(
                        coupon,
                        "Thêm mã giảm giá thành công", 201
                )
        );
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<CouponDTO>>> getAllCoupons() {
        List<CouponDTO> coupons = couponService.getAllCoupons();
        return ResponseEntity.ok(
                ApiResponse.success(
                        coupons,
                        "Lấy danh sách mã giảm giá thành công"
                )
        );
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<CouponDTO>> getCouponById(@PathVariable String id) {
        CouponDTO coupon = couponService.getCouponById(id);
        return ResponseEntity.ok(
                ApiResponse.success(
                        coupon,
                        "Lấy thông tin mã giảm giá thành công"
                )
        );
    }


    @GetMapping("/code/{code}")
    public ResponseEntity<ApiResponse<CouponDTO>> getCouponByCode(@PathVariable String code) {
        CouponDTO coupon = couponService.getCouponByCode(code);
        return ResponseEntity.ok(
                ApiResponse.success(
                        coupon,
                        "Lấy mã giảm giá thành công"
                )
        );
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<CouponDTO>> updateCoupon(@PathVariable String id, @Valid @RequestBody CouponRequest request) {
        CouponDTO coupon = couponService.updateCoupon(id, request);
        return ResponseEntity.ok(
                ApiResponse.success(
                        coupon,
                        "Cập nhật mã giảm giá thành công"
                )
        );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteCoupon(@PathVariable String id) {
        couponService.deleteCoupon(id);
        return ResponseEntity.ok(
                ApiResponse.success(
                        null,
                        "Xóa mã giảm giá thành công"
                )
        );
    }
}
