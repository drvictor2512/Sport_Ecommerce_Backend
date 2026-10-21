package backend.service;

import backend.util.ActorValidation;
import backend.dto.coupon.CouponDTO;
import backend.dto.coupon.CouponPreviewDTO;
import backend.dto.coupon.CouponPreviewRequest;
import backend.dto.coupon.CouponRequest;
import backend.exception.CouponNotApplicableException;
import backend.exception.ResourceConflictException;
import backend.exception.ResourceNotFoundException;
import backend.model.Coupon;
import backend.model.CouponDiscountType;
import backend.model.CouponStatus;
import backend.repository.CouponRepository;
import backend.util.CatalogText;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class CouponService {
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final int MONEY_SCALE = 4;
    private static final String NOT_APPLICABLE = "Mã giảm giá không hợp lệ hoặc không còn áp dụng";

    private final CouponRepository couponRepository;
    private final Clock clock;
    private final AdminWrites adminWrites;

    public CouponService(CouponRepository couponRepository, Clock clock, AdminWrites adminWrites) {
        this.couponRepository = couponRepository;
        this.clock = clock;
        this.adminWrites = adminWrites;
    }

    public CouponDTO createCoupon(CouponRequest request, String actor) {
        ActorValidation.requireActor(actor);
        validateBusinessRules(request);
        String code = CatalogText.couponCode(request.getCode());
        ensureUniqueCode(code, null);

        LocalDateTime now = LocalDateTime.now(clock);
        Coupon coupon = Coupon.builder()
                .code(code)
                .codeKey(code)
                .createdAt(now)
                .updatedAt(now)
                .discountType(request.getDiscountType())
                .discountValue(request.getDiscountValue())
                .minOrderAmount(defaultMinimum(request.getMinOrderAmount()))
                .maxDiscountAmount(request.getMaxDiscountAmount())
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .usageLimit(request.getUsageLimit())
                .usedCount(0)
                .status(request.getStatus())
                .build();

        return convertToDTO(adminWrites.saveCoupon(coupon, actor, true));
    }

    public List<CouponDTO> getAllCoupons() {
        return couponRepository.findAll().stream().map(this::convertToDTO).toList();
    }

    public CouponDTO getCouponById(String id) {
        return convertToDTO(findById(id));
    }

    public CouponDTO getCouponByCode(String code) {
        return convertToDTO(findByCodeForManagement(code));
    }

    public CouponDTO updateCoupon(String id, CouponRequest request, String actor) {
        ActorValidation.requireActor(actor);
        Coupon coupon = findById(id);
        validateBusinessRules(request);
        validateUsageLimit(request.getUsageLimit(), coupon.getUsedCount());

        String code = CatalogText.couponCode(request.getCode());
        ensureUniqueCode(code, coupon.getId());

        coupon.setCode(code);
        coupon.setCodeKey(code);
        coupon.setUpdatedAt(LocalDateTime.now(clock));
        coupon.setDiscountType(request.getDiscountType());
        coupon.setDiscountValue(request.getDiscountValue());
        coupon.setMinOrderAmount(defaultMinimum(request.getMinOrderAmount()));
        coupon.setMaxDiscountAmount(request.getMaxDiscountAmount());
        coupon.setStartDate(request.getStartDate());
        coupon.setEndDate(request.getEndDate());
        coupon.setUsageLimit(request.getUsageLimit());
        coupon.setStatus(request.getStatus());

        return convertToDTO(adminWrites.saveCoupon(coupon, actor, false));
    }

    public void deleteCoupon(String id, String actor) {
        ActorValidation.requireActor(actor);
        Coupon coupon = findById(id);
        if (coupon.getUsedCount() > 0 || coupon.isHasBeenUsed()) {
            throw new ResourceConflictException(
                    "Mã giảm giá đã phát sinh lượt dùng; hãy chuyển trạng thái sang INACTIVE để giữ lịch sử");
        }
        adminWrites.deleteCoupon(coupon, actor);
    }

    /**
     * Calculates an advisory discount without mutating usedCount. Checkout must load its own cart total,
     * validate again and consume a usage atomically; client-supplied preview totals are never authoritative.
     */
    public CouponPreviewDTO preview(CouponPreviewRequest request) {
        if (request == null || request.orderAmount() == null || request.orderAmount().signum() <= 0) {
            throw new IllegalArgumentException("Tạm tính đơn hàng phải lớn hơn 0");
        }
        String code = CatalogText.couponCode(request.code());
        Coupon coupon = couponRepository.findByCodeKey(code)
                .orElseThrow(() -> new CouponNotApplicableException(NOT_APPLICABLE));
        LocalDateTime now = LocalDateTime.now(clock);
        ensureApplicable(coupon, request.orderAmount(), now);

        BigDecimal discount = coupon.getDiscountType() == CouponDiscountType.PERCENT
                ? request.orderAmount().multiply(coupon.getDiscountValue()).divide(ONE_HUNDRED)
                : coupon.getDiscountValue();
        // Round the calculation first, then enforce bounds on the same 4-decimal grid.
        // Legacy money can have more fractional digits; HALF_UP on the cap itself could exceed it.
        BigDecimal ceiling = request.orderAmount();
        if (coupon.getDiscountType() == CouponDiscountType.FIXED) ceiling = ceiling.min(coupon.getDiscountValue());
        if (coupon.getMaxDiscountAmount() != null) ceiling = ceiling.min(coupon.getMaxDiscountAmount());
        discount = money(discount).min(ceiling.setScale(MONEY_SCALE, RoundingMode.DOWN));
        BigDecimal orderAmount = money(request.orderAmount());
        BigDecimal payable = money(orderAmount.subtract(discount).max(ZERO));

        return new CouponPreviewDTO(coupon.getCode(), coupon.getDiscountType(), orderAmount, discount, payable);
    }

    private void ensureApplicable(Coupon coupon, BigDecimal orderAmount, LocalDateTime now) {
        validateStoredPolicy(coupon);
        boolean exhausted = coupon.getUsageLimit() > 0 && coupon.getUsedCount() >= coupon.getUsageLimit();
        if (coupon.getStatus() != CouponStatus.ACTIVE
                || now.isBefore(coupon.getStartDate()) || now.isAfter(coupon.getEndDate()) || exhausted) {
            throw new CouponNotApplicableException(NOT_APPLICABLE);
        }
        BigDecimal minimum = defaultMinimum(coupon.getMinOrderAmount());
        if (orderAmount.compareTo(minimum) < 0) {
            throw new CouponNotApplicableException("Đơn hàng chưa đạt giá trị tối thiểu của mã giảm giá");
        }
    }

    // Called with the coupon loaded in the checkout session, never with a client-supplied total.
    BigDecimal checkoutDiscount(Coupon coupon, BigDecimal itemsTotal, LocalDateTime now) {
        ensureApplicable(coupon, itemsTotal, now);
        BigDecimal raw = coupon.getDiscountType() == CouponDiscountType.PERCENT
                ? itemsTotal.multiply(coupon.getDiscountValue()).divide(ONE_HUNDRED) : coupon.getDiscountValue();
        BigDecimal ceiling = itemsTotal;
        if (coupon.getMaxDiscountAmount() != null) ceiling = ceiling.min(coupon.getMaxDiscountAmount());
        BigDecimal discount = raw.min(ceiling).setScale(0, RoundingMode.DOWN);
        if (discount.signum() <= 0) throw new CouponNotApplicableException("Mã không tạo được mức giảm nguyên đồng");
        return discount;
    }

    private void validateStoredPolicy(Coupon coupon) {
        // Startup audit is a deployment check. A document can still change while the API is running.
        // Reuse the write rules so malformed numeric/date policies never reach the calculator.
        try {
            validateBusinessRules(new CouponRequest(coupon.getCode(), coupon.getDiscountType(),
                    coupon.getDiscountValue(), coupon.getMinOrderAmount(), coupon.getMaxDiscountAmount(),
                    coupon.getStartDate(), coupon.getEndDate(), coupon.getUsageLimit(), coupon.getStatus()));
        } catch (IllegalArgumentException e) {
            throw new CouponNotApplicableException(NOT_APPLICABLE);
        }
        if (coupon.getUsedCount() < 0
                || (coupon.getUsageLimit() > 0 && coupon.getUsedCount() > coupon.getUsageLimit())) {
            throw new CouponNotApplicableException(NOT_APPLICABLE);
        }
    }

    private void validateBusinessRules(CouponRequest request) {
        if (request == null || request.getDiscountType() == null || request.getStatus() == null
                || request.getDiscountValue() == null || request.getUsageLimit() == null) {
            throw new IllegalArgumentException("Thông tin mã giảm giá không đầy đủ");
        }
        CatalogText.couponCode(request.getCode());
        if (request.getDiscountValue().signum() <= 0) {
            throw new IllegalArgumentException("Giá trị giảm phải lớn hơn 0");
        }
        if (request.getMinOrderAmount() != null && request.getMinOrderAmount().signum() < 0) {
            throw new IllegalArgumentException("Giá trị đơn hàng tối thiểu không được âm");
        }
        if (request.getMaxDiscountAmount() != null && request.getMaxDiscountAmount().signum() <= 0) {
            throw new IllegalArgumentException("Mức giảm tối đa phải lớn hơn 0");
        }
        if (request.getDiscountType() == CouponDiscountType.PERCENT
                && (request.getDiscountValue().compareTo(ONE_HUNDRED) > 0
                || request.getMaxDiscountAmount() == null)) {
            throw new IllegalArgumentException(
                    "Coupon PERCENT phải có giá trị không quá 100 và mức giảm tối đa");
        }
        if (request.getUsageLimit() < 0) {
            throw new IllegalArgumentException("Giới hạn sử dụng không được âm");
        }
        if (request.getStartDate() == null || request.getEndDate() == null
                || !request.getStartDate().isBefore(request.getEndDate())) {
            throw new IllegalArgumentException("Ngày bắt đầu phải trước ngày kết thúc");
        }
    }

    private void validateUsageLimit(int usageLimit, int usedCount) {
        // Zero is the explicit unlimited sentinel.
        if (usageLimit > 0 && usageLimit < usedCount) {
            throw new ResourceConflictException("Giới hạn sử dụng không thể thấp hơn số lượt đã dùng");
        }
    }

    private void ensureUniqueCode(String code, String excludedId) {
        if (couponRepository.existsByCodeKeyAndIdNot(code, excludedId)
                || couponRepository.existsByNormalizedCodeExcludingId(CatalogText.exactTrimmedRegex(code), excludedId)) {
            throw new ResourceConflictException("Mã giảm giá đã tồn tại");
        }
    }

    private Coupon findById(String id) {
        return couponRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy mã giảm giá"));
    }

    private Coupon findByCodeForManagement(String code) {
        String normalized = CatalogText.couponCode(code);
        var canonical = couponRepository.findByCodeKey(normalized);
        if (canonical.isPresent()) return canonical.get();

        List<Coupon> matches = couponRepository.findByNormalizedCode(
                CatalogText.exactTrimmedRegex(normalized), PageRequest.of(0, 2));
        if (matches.isEmpty()) throw new ResourceNotFoundException("Mã giảm giá không tồn tại");
        if (matches.size() > 1) {
            throw new ResourceConflictException(
                    "Có nhiều mã giảm giá trùng code. Vui lòng liên hệ quản trị viên");
        }
        return matches.getFirst();
    }

    private BigDecimal defaultMinimum(BigDecimal value) {
        return value == null ? ZERO : value;
    }

    private BigDecimal money(BigDecimal value) {
        return value.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    private CouponDTO convertToDTO(Coupon coupon) {
        return CouponDTO.builder()
                .id(coupon.getId())
                .code(coupon.getCode())
                .discountType(coupon.getDiscountType())
                .discountValue(coupon.getDiscountValue())
                .minOrderAmount(defaultMinimum(coupon.getMinOrderAmount()))
                .maxDiscountAmount(coupon.getMaxDiscountAmount())
                .startDate(coupon.getStartDate())
                .endDate(coupon.getEndDate())
                .usageLimit(coupon.getUsageLimit())
                .usedCount(coupon.getUsedCount())
                .hasBeenUsed(coupon.isHasBeenUsed() || coupon.getUsedCount() > 0)
                .status(coupon.getStatus())
                .createdAt(coupon.getCreatedAt())
                .updatedAt(coupon.getUpdatedAt())
                .build();
    }
}
