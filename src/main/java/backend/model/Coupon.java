package backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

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

    private String discountType;
    private BigDecimal discountValue;

    private BigDecimal minOrderAmount;
    private BigDecimal maxDiscountAmount;

    private LocalDateTime startDate;
    private LocalDateTime endDate;

    private int usageLimit;
    private int usedCount;

    private String status;
}
