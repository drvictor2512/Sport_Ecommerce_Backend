package backend.service;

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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@ExtendWith(MockitoExtension.class)
class CouponServiceTest {
    private static final Instant NOW = Instant.parse("2026-10-15T00:00:00Z");
    private static final LocalDateTime START = LocalDateTime.of(2026, 10, 1, 0, 0);
    private static final LocalDateTime END = LocalDateTime.of(2026, 10, 31, 0, 0);

    @Mock private CouponRepository repository;
    @Mock private AdminWrites writes;
    private CouponService service;
    private Coupon coupon;

    @BeforeEach
    void setUp() {
        service = new CouponService(repository, Clock.fixed(NOW, ZoneOffset.UTC), writes);
        lenient().when(writes.saveCoupon(any(), anyString(), anyBoolean())).thenAnswer(call -> repository.save(call.getArgument(0)));
        lenient().doAnswer(call -> { repository.delete(call.getArgument(0)); return null; }).when(writes).deleteCoupon(any(), anyString());
        coupon = Coupon.builder().id("coupon-id").code("SALE10").codeKey("SALE10")
                .discountType(CouponDiscountType.FIXED).discountValue(BigDecimal.TEN)
                .minOrderAmount(BigDecimal.ZERO).startDate(START).endDate(END)
                .usageLimit(10).usedCount(3).status(CouponStatus.ACTIVE).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"sale10", " SALE10 ", "\tsAlE10\n"})
    void createNormalizesCodeDefaultsMinimumAndStartsUsageAtZero(String inputCode) {
        when(repository.save(any(Coupon.class))).thenAnswer(call -> call.getArgument(0));

        var result = service.createCoupon(request(inputCode), "admin");

        assertThat(result.getCode()).isEqualTo("SALE10");
        assertThat(result.getMinOrderAmount()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(result.getUsedCount()).isZero();
        verify(repository).existsByNormalizedCodeExcludingId(CatalogText.exactTrimmedRegex("SALE10"), null);
    }

    @Test
    void duplicateCreateDoesNotSave() {
        when(repository.existsByCodeKeyAndIdNot("SALE10", null)).thenReturn(true);
        assertThatThrownBy(() -> service.createCoupon(request("SALE10"), "admin"))
                .isInstanceOf(ResourceConflictException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void updatePreservesUsedCountAndAllowsZeroAsUnlimited() {
        when(repository.findById("coupon-id")).thenReturn(Optional.of(coupon));
        when(repository.save(any(Coupon.class))).thenAnswer(call -> call.getArgument(0));
        CouponRequest request = request(" vip10 ");
        request.setUsageLimit(0);

        var result = service.updateCoupon("coupon-id", request, "admin");

        assertThat(result.getCode()).isEqualTo("VIP10");
        assertThat(result.getUsageLimit()).isZero();
        assertThat(result.getUsedCount()).isEqualTo(3);
    }

    @Test
    void updateCannotSetFiniteLimitBelowUsedCount() {
        when(repository.findById("coupon-id")).thenReturn(Optional.of(coupon));
        CouponRequest request = request("SALE10");
        request.setUsageLimit(2);

        assertThatThrownBy(() -> service.updateCoupon("coupon-id", request, "admin"))
                .isInstanceOf(ResourceConflictException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void percentRequiresCapAndCannotExceedOneHundred() {
        CouponRequest request = request("PERCENT");
        request.setDiscountType(CouponDiscountType.PERCENT);
        request.setDiscountValue(new BigDecimal("101"));

        assertThatThrownBy(() -> service.createCoupon(request, "admin")).isInstanceOf(IllegalArgumentException.class);
        request.setDiscountValue(BigDecimal.TEN);
        assertThatThrownBy(() -> service.createCoupon(request, "admin")).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void equalOrReversedDateRangeIsRejected() {
        CouponRequest request = request("SALE10");
        request.setEndDate(START);
        assertThatThrownBy(() -> service.createCoupon(request, "admin")).isInstanceOf(IllegalArgumentException.class);
        request.setEndDate(START.minusSeconds(1));
        assertThatThrownBy(() -> service.createCoupon(request, "admin")).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {" ", "SALE.*", "SALE 10", "MÃGIẢM", "A2345678901234567890123456789012345678901234567890123456789012345"})
    void invalidCodeIsRejectedBeforeRepositoryAccess(String code) {
        assertThatThrownBy(() -> service.createCoupon(request(code), "admin")).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"discount", "minimum", "maximum", "usage"})
    void negativeBusinessValuesAreRejectedBeforeRepositoryAccess(String field) {
        CouponRequest request = request("SALE10");
        switch (field) {
            case "discount" -> request.setDiscountValue(BigDecimal.ZERO);
            case "minimum" -> request.setMinOrderAmount(BigDecimal.valueOf(-1));
            case "maximum" -> request.setMaxDiscountAmount(BigDecimal.ZERO);
            case "usage" -> request.setUsageLimit(-1);
            default -> throw new AssertionError(field);
        }
        assertThatThrownBy(() -> service.createCoupon(request, "admin")).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void fixedPreviewNeverMakesPayableAmountNegativeAndDoesNotWrite() {
        coupon.setDiscountValue(new BigDecimal("150"));
        when(repository.findByCodeKey("SALE10")).thenReturn(Optional.of(coupon));

        var preview = service.preview(new CouponPreviewRequest(" sale10 ", new BigDecimal("100")));

        assertThat(preview.discountAmount()).isEqualByComparingTo("100.0000");
        assertThat(preview.payableAmount()).isEqualByComparingTo("0.0000");
        verify(repository, never()).save(any());
    }

    @Test
    void percentPreviewUsesCapAndRoundsHalfUpToFourDecimals() {
        coupon.setDiscountType(CouponDiscountType.PERCENT);
        coupon.setDiscountValue(new BigDecimal("33.3333"));
        coupon.setMaxDiscountAmount(new BigDecimal("20"));
        when(repository.findByCodeKey("SALE10")).thenReturn(Optional.of(coupon));

        var capped = service.preview(new CouponPreviewRequest("SALE10", new BigDecimal("100")));
        assertThat(capped.discountAmount()).isEqualByComparingTo("20.0000");

        coupon.setMaxDiscountAmount(new BigDecimal("1000"));
        var rounded = service.preview(new CouponPreviewRequest("SALE10", new BigDecimal("10")));
        assertThat(rounded.discountAmount()).isEqualByComparingTo("3.3333");
        assertThat(rounded.payableAmount()).isEqualByComparingTo("6.6667");
    }

    @ParameterizedTest
    @ValueSource(strings = {"3.33335", "0.00009"})
    void legacyCapCannotBeExceededByRounding(String cap) {
        coupon.setDiscountType(CouponDiscountType.PERCENT);
        coupon.setDiscountValue(new BigDecimal("100"));
        coupon.setMaxDiscountAmount(new BigDecimal(cap));
        when(repository.findByCodeKey("SALE10")).thenReturn(Optional.of(coupon));

        var result = service.preview(new CouponPreviewRequest("SALE10", BigDecimal.TEN));

        assertThat(result.discountAmount()).isLessThanOrEqualTo(coupon.getMaxDiscountAmount());
        assertThat(result.discountAmount().add(result.payableAmount())).isEqualByComparingTo(result.orderAmount());
    }

    @ParameterizedTest
    @ValueSource(strings = {"type", "value", "start", "end", "negativeValue", "negativeMinimum",
            "negativeCap", "negativeUsage", "negativeUsed", "usageOverflow", "dateRange", "percentCap", "percentValue"})
    void invalidPersistedPolicyIsRejectedWithoutWriting(String field) {
        switch (field) {
            case "type" -> coupon.setDiscountType(null);
            case "value" -> coupon.setDiscountValue(null);
            case "start" -> coupon.setStartDate(null);
            case "end" -> coupon.setEndDate(null);
            case "negativeValue" -> coupon.setDiscountValue(BigDecimal.valueOf(-10));
            case "negativeMinimum" -> coupon.setMinOrderAmount(BigDecimal.valueOf(-1));
            case "negativeCap" -> coupon.setMaxDiscountAmount(BigDecimal.valueOf(-1));
            case "negativeUsage" -> coupon.setUsageLimit(-1);
            case "negativeUsed" -> coupon.setUsedCount(-1);
            case "usageOverflow" -> coupon.setUsedCount(11);
            case "dateRange" -> coupon.setEndDate(START);
            case "percentCap" -> coupon.setDiscountType(CouponDiscountType.PERCENT);
            case "percentValue" -> {
                coupon.setDiscountType(CouponDiscountType.PERCENT);
                coupon.setDiscountValue(new BigDecimal("101"));
                coupon.setMaxDiscountAmount(BigDecimal.TEN);
            }
            default -> throw new AssertionError(field);
        }
        when(repository.findByCodeKey("SALE10")).thenReturn(Optional.of(coupon));

        assertThatThrownBy(() -> service.preview(new CouponPreviewRequest("SALE10", BigDecimal.TEN)))
                .isInstanceOf(CouponNotApplicableException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void minimumOrderIsInclusiveAndLowerAmountIsRejected() {
        coupon.setMinOrderAmount(new BigDecimal("100"));
        when(repository.findByCodeKey("SALE10")).thenReturn(Optional.of(coupon));

        assertThat(service.preview(new CouponPreviewRequest("SALE10", new BigDecimal("100"))).discountAmount())
                .isEqualByComparingTo("10.0000");
        assertThatThrownBy(() -> service.preview(new CouponPreviewRequest("SALE10", new BigDecimal("99.9999"))))
                .isInstanceOf(CouponNotApplicableException.class)
                .hasMessageContaining("tối thiểu");
    }

    enum Unusable { INACTIVE, FUTURE, EXPIRED, EXHAUSTED }

    @ParameterizedTest
    @EnumSource(Unusable.class)
    void unusableCouponIsRejectedWithStableMessage(Unusable state) {
        switch (state) {
            case INACTIVE -> coupon.setStatus(CouponStatus.INACTIVE);
            case FUTURE -> coupon.setStartDate(LocalDateTime.of(2026, 10, 16, 0, 0));
            case EXPIRED -> coupon.setEndDate(LocalDateTime.of(2026, 10, 14, 0, 0));
            case EXHAUSTED -> coupon.setUsedCount(coupon.getUsageLimit());
        }
        when(repository.findByCodeKey("SALE10")).thenReturn(Optional.of(coupon));

        assertThatThrownBy(() -> service.preview(new CouponPreviewRequest("SALE10", BigDecimal.valueOf(100))))
                .isInstanceOf(CouponNotApplicableException.class)
                .hasMessage("Mã giảm giá không hợp lệ hoặc không còn áp dụng");
    }

    @Test
    void zeroUsageLimitIsUnlimitedAndTimeBoundariesAreInclusive() {
        coupon.setUsageLimit(0);
        coupon.setUsedCount(Integer.MAX_VALUE);
        coupon.setStartDate(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        when(repository.findByCodeKey("SALE10")).thenReturn(Optional.of(coupon));
        assertThat(service.preview(new CouponPreviewRequest("SALE10", BigDecimal.valueOf(100))).discountAmount())
                .isEqualByComparingTo("10.0000");

        coupon.setStartDate(START);
        coupon.setEndDate(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        assertThat(service.preview(new CouponPreviewRequest("SALE10", BigDecimal.valueOf(100))).discountAmount())
                .isEqualByComparingTo("10.0000");
    }

    @Test
    void unknownPreviewCodeIsNotApplicableRatherThanAnAdminNotFoundResponse() {
        assertThatThrownBy(() -> service.preview(new CouponPreviewRequest("UNKNOWN", BigDecimal.TEN)))
                .isInstanceOf(CouponNotApplicableException.class);
    }

    @Test
    void managementLookupStillDetectsAmbiguousLegacyCodes() {
        when(repository.findByNormalizedCode(CatalogText.exactTrimmedRegex("SALE10"), PageRequest.of(0, 2)))
                .thenReturn(List.of(coupon, Coupon.builder().id("other").code(" sale10 ").build()));
        assertThatThrownBy(() -> service.getCouponByCode("sale10"))
                .isInstanceOf(ResourceConflictException.class);
    }

    @Test
    void missingCouponCannotBeUpdatedOrDeleted() {
        assertThatThrownBy(() -> service.updateCoupon("missing", request("SALE10"), "admin"))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.deleteCoupon("missing", "admin"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void usedCouponCannotBeHardDeleted() {
        when(repository.findById("coupon-id")).thenReturn(Optional.of(coupon));
        assertThatThrownBy(() -> service.deleteCoupon("coupon-id", "admin"))
                .isInstanceOf(ResourceConflictException.class)
                .hasMessageContaining("INACTIVE");
        verify(repository, never()).delete(any());
    }

    @Test
    void unusedCouponCanBeDeleted() {
        coupon.setUsedCount(0);
        when(repository.findById("coupon-id")).thenReturn(Optional.of(coupon));
        service.deleteCoupon("coupon-id", "admin");
        verify(repository).delete(coupon);
    }

    @Test
    void couponUsedBeforeCannotBeDeletedAfterAllItsOrdersWereCancelled() {
        coupon.setUsedCount(0); coupon.setHasBeenUsed(true);
        when(repository.findById("coupon-id")).thenReturn(Optional.of(coupon));
        assertThatThrownBy(() -> service.deleteCoupon("coupon-id", "admin")).isInstanceOf(ResourceConflictException.class);
        verify(repository, never()).delete(any());
    }

    private CouponRequest request(String code) {
        return new CouponRequest(code, CouponDiscountType.FIXED, BigDecimal.TEN, null, null,
                START, END, 10, CouponStatus.ACTIVE);
    }

    @Test
    void codDiscountRoundsDownAndCapsWholeVndWithoutChangingAdvisoryPreviewPolicy() {
        coupon.setDiscountType(CouponDiscountType.PERCENT); coupon.setDiscountValue(new BigDecimal("10.5"));
        coupon.setMaxDiscountAmount(new BigDecimal("25000.9"));
        assertThat(service.checkoutDiscount(coupon, new BigDecimal("100001"), LocalDateTime.ofInstant(NOW, ZoneOffset.UTC))).isEqualByComparingTo("10500");
        assertThat(service.checkoutDiscount(coupon, new BigDecimal("1000000"), LocalDateTime.ofInstant(NOW, ZoneOffset.UTC))).isEqualByComparingTo("25000");
        assertThat(coupon.getUsedCount()).isEqualTo(3); verifyNoInteractions(repository);
    }
    @Test
    void codFixedDiscountCannotExceedItemsTotalOrConsumeCouponForZeroWholeVnd() {
        coupon.setDiscountValue(new BigDecimal("200000.9"));
        assertThat(service.checkoutDiscount(coupon, new BigDecimal("100001"), LocalDateTime.ofInstant(NOW, ZoneOffset.UTC))).isEqualByComparingTo("100001");
        coupon.setDiscountValue(new BigDecimal("0.9"));
        assertThatThrownBy(() -> service.checkoutDiscount(coupon, new BigDecimal("100001"), LocalDateTime.ofInstant(NOW, ZoneOffset.UTC)))
                .isInstanceOf(backend.exception.CouponNotApplicableException.class);
    }
}
