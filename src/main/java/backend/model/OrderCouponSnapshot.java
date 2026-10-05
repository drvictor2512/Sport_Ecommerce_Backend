package backend.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

public record OrderCouponSnapshot(String couponId, String code, CouponDiscountType discountType,
        @Field(targetType = FieldType.DECIMAL128) BigDecimal discountValue,
        @Field(targetType = FieldType.DECIMAL128) BigDecimal minOrderAmount,
        @Field(targetType = FieldType.DECIMAL128) BigDecimal maxDiscountAmount,
        LocalDateTime startDate, LocalDateTime endDate) {
    public static OrderCouponSnapshot from(Coupon c) {
        return new OrderCouponSnapshot(c.getId(), c.getCode(), c.getDiscountType(), c.getDiscountValue(),
                c.getMinOrderAmount(), c.getMaxDiscountAmount(), c.getStartDate(), c.getEndDate());
    }
}
