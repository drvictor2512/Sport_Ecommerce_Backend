package backend.model;

import lombok.*;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.mapping.*;
import java.math.BigDecimal;
import java.time.Instant;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
@Document("payments")
public class Payment {
    @MongoId(FieldType.STRING) private String id; // VNPay TxnRef: deterministic, alphanumeric.
    @Version private Long version;
    private Integer schemaVersion;
    private String orderId;
    private String userId;
    private String merchant;
    private String currency;
    @Field(targetType = FieldType.DECIMAL128) private BigDecimal amount;
    private OnlinePaymentState state;
    private String paymentUrl;
    private Instant createdAt;
    private Instant expiresAt;
    private Instant updatedAt;
    private Instant paidAt;
    private String transactionNo;
    private String responseCode;
    private String transactionStatus;
}
