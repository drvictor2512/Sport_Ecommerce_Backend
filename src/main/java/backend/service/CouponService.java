package backend.service;

import backend.dto.coupon.CouponDTO;
import backend.dto.coupon.CouponRequest;
import backend.model.Coupon;
import backend.repository.CouponRepository;
import backend.exception.ResourceConflictException;
import backend.exception.ResourceNotFoundException;
import backend.util.CatalogText;
import org.springframework.data.domain.PageRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class CouponService {
    @Autowired
    private CouponRepository couponRepository;

    public CouponDTO createCoupon(CouponRequest request) {
        String code = CatalogText.couponCode(request.getCode());
        validateDates(request);
        ensureUniqueCode(code, null);
        Coupon coupon = Coupon.builder()
                .code(code)
                .codeKey(code)
                .createdAt(LocalDateTime.now(java.time.ZoneOffset.UTC))
                .updatedAt(LocalDateTime.now(java.time.ZoneOffset.UTC))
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
                                new ResourceNotFoundException(
                                        "Không tìm thấy mã giảm giá"
                                )
                        );

        return convertToDTO(coupon);
    }

    public CouponDTO getCouponByCode(String code) {
        String normalized = CatalogText.couponCode(code);
        var canonical = couponRepository.findByCodeKey(normalized);
        if (canonical.isPresent()) return convertToDTO(canonical.get());
        // Defensive legacy lookup; migrated records use the indexed canonical lookup above.
        List<Coupon> matches = couponRepository.findByNormalizedCode(
                CatalogText.exactTrimmedRegex(normalized), PageRequest.of(0, 2));
        if (matches.isEmpty()) {
            throw new ResourceNotFoundException("Mã giảm giá không tồn tại");
        }
        if (matches.size() > 1) {
            throw new ResourceConflictException("Có nhiều mã giảm giá trùng code. Vui lòng liên hệ quản trị viên");
        }
        return convertToDTO(matches.getFirst());
    }


    public CouponDTO updateCoupon(String id, CouponRequest request) {

        Coupon coupon = couponRepository.findById(id)
                        .orElseThrow(() ->
                                new ResourceNotFoundException(
                                        "Không tìm thấy mã giảm giá"
                                )
                        );

        String code = CatalogText.couponCode(request.getCode());
        validateDates(request);
        ensureUniqueCode(code, coupon.getId());

        coupon.setCode(code);
        coupon.setCodeKey(code);
        coupon.setUpdatedAt(LocalDateTime.now(java.time.ZoneOffset.UTC));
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
            throw new ResourceNotFoundException("Không tìm thấy mã giảm giá");
        }
        couponRepository.deleteById(id);
    }

    private void validateDates(CouponRequest request) {
        if (request.getStartDate() == null || request.getEndDate() == null) {
            throw new IllegalArgumentException("Ngày bắt đầu và ngày kết thúc không được để trống");
        }
        if (request.getStartDate().isAfter(request.getEndDate())) {
            throw new IllegalArgumentException("Ngày bắt đầu không được sau ngày kết thúc");
        }
    }

    private void ensureUniqueCode(String code, String excludedId) {
        if (couponRepository.existsByCodeKeyAndIdNot(code, excludedId)
                || couponRepository.existsByNormalizedCodeExcludingId(CatalogText.exactTrimmedRegex(code), excludedId)) {
            throw new ResourceConflictException("Mã giảm giá đã tồn tại");
        }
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
                .createdAt(coupon.getCreatedAt())
                .updatedAt(coupon.getUpdatedAt())
                .build();
    }
}
