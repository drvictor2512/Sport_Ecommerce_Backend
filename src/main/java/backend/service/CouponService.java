package backend.service;

import backend.dto.coupon.CouponDTO;
import backend.dto.coupon.CouponRequest;
import backend.model.Coupon;
import backend.repository.CouponRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class CouponService {
    @Autowired
    private CouponRepository couponRepository;

    public CouponDTO createCoupon(CouponRequest request) {
        if (couponRepository.existsByCode(request.getCode())) {
            throw new IllegalArgumentException("Mã giảm giá đã tồn tại");
        }

        if (request.getStartDate().isAfter(request.getEndDate())) {
            throw new IllegalArgumentException("Ngày bắt đầu phải trước ngày kết thúc");
        }
        Coupon coupon = Coupon.builder()
                .code(request.getCode())
                .discountType(request.getDiscountType())
                .discountValue(request.getDiscountValue())
                .minOrderAmount(request.getMinOrderAmount())
                .maxDiscountAmount(request.getMaxDiscountAmount())
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .usageLimit(request.getUsageLimit())
                .usedCount(0)
                .status(request.getStatus())
                .build();

        return convertToDTO(couponRepository.save(coupon));
    }

    public List<CouponDTO> getAllCoupons() {
        return couponRepository.findAll()
                .stream()
                .map(this::convertToDTO)
                .toList();
    }

    public CouponDTO getCouponById(String id) {

        Coupon coupon = couponRepository.findById(id)
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "Không tìm thấy mã giảm giá"
                                )
                        );

        return convertToDTO(coupon);
    }

    public CouponDTO getCouponByCode(String code) {

        Coupon coupon = couponRepository.findByCode(code)
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "Mã giảm giá không tồn tại"
                                )
                        );

        return convertToDTO(coupon);
    }


    public CouponDTO updateCoupon(String id, CouponRequest request) {

        Coupon coupon = couponRepository.findById(id)
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "Không tìm thấy mã giảm giá"
                                )
                        );

        if (request.getStartDate().isAfter(request.getEndDate())) {
            throw new IllegalArgumentException(
                    "Ngày bắt đầu phải trước ngày kết thúc"
            );
        }

        coupon.setCode(request.getCode());
        coupon.setDiscountType(request.getDiscountType());
        coupon.setDiscountValue(request.getDiscountValue());
        coupon.setMinOrderAmount(request.getMinOrderAmount());
        coupon.setMaxDiscountAmount(request.getMaxDiscountAmount());
        coupon.setStartDate(request.getStartDate());
        coupon.setEndDate(request.getEndDate());
        coupon.setUsageLimit(request.getUsageLimit());
        coupon.setStatus(request.getStatus());

        return convertToDTO(couponRepository.save(coupon));
    }

    public void deleteCoupon(String id) {
        if (!couponRepository.existsById(id)) {
            throw new IllegalArgumentException("Không tìm thấy mã giảm giá");
        }
        couponRepository.deleteById(id);
    }

    private CouponDTO convertToDTO(Coupon coupon) {
        return CouponDTO.builder()
                .id(coupon.getId())
                .code(coupon.getCode())
                .discountType(coupon.getDiscountType())
                .discountValue(coupon.getDiscountValue())
                .minOrderAmount(coupon.getMinOrderAmount())
                .maxDiscountAmount(coupon.getMaxDiscountAmount())
                .startDate(coupon.getStartDate())
                .endDate(coupon.getEndDate())
                .usageLimit(coupon.getUsageLimit())
                .usedCount(coupon.getUsedCount())
                .status(coupon.getStatus())
                .build();
    }
}