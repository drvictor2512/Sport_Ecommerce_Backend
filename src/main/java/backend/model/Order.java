package backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "orders")
public class Order {

    @MongoId(FieldType.STRING)
    private String id;

    private String orderCode;
    private String userId;
    private String couponId;

    private LocalDateTime orderDate;

    private OrderStatus status;
    private String shippingAddress;
    private String paymentMethod;

    private Instant createdAt;
    private Instant updatedAt;

    // APIs expose schemaVersion=1 COD/VNPAY orders; legacy records are not migrated or guessed.
    private Integer schemaVersion;
    @Version private Long version;
    private String idempotencyKey;
    private String requestHash;
    private Long cartVersion;
    private String currency;
    private PaymentStatus paymentStatus;
    private ShippingRecipient recipient;
    private List<OrderItemSnapshot> items;
    private OrderCouponSnapshot coupon;
    @Field(targetType = FieldType.DECIMAL128) private BigDecimal itemsTotal;
    @Field(targetType = FieldType.DECIMAL128) private BigDecimal discountAmount;
    @Field(targetType = FieldType.DECIMAL128) private BigDecimal shippingFee;
    @Field(targetType = FieldType.DECIMAL128) private BigDecimal grandTotal;
    private List<OrderStatusEvent> history;
}
