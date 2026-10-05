package backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "coupons")
public class Coupon {

    @Id
    private String id;

    private String code;
    private String codeKey;
    @org.springframework.data.annotation.Version
    private Long version;
    @org.springframework.data.annotation.CreatedDate
    private LocalDateTime createdAt;
    @org.springframework.data.annotation.LastModifiedDate
    private LocalDateTime updatedAt;

    private CouponDiscountType discountType;
    @Field(targetType = FieldType.DECIMAL128)
    private BigDecimal discountValue;

    @Field(targetType = FieldType.DECIMAL128)
    private BigDecimal minOrderAmount;
    @Field(targetType = FieldType.DECIMAL128)
    private BigDecimal maxDiscountAmount;

    private LocalDateTime startDate;
    private LocalDateTime endDate;

    private int usageLimit;
    private int usedCount;
    // Sticky marker: cancellation frees quota but must not make historical coupons hard-deletable again.
    private boolean hasBeenUsed;

    private CouponStatus status;
}
