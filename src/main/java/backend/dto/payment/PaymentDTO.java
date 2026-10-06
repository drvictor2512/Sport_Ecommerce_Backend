package backend.dto.payment;

import backend.model.*;
import java.math.BigDecimal;
import java.time.Instant;

public record PaymentDTO(String id, String orderId, OnlinePaymentState state, String currency, BigDecimal amount,
                         String paymentUrl, Instant expiresAt, boolean linkExpired, Instant paidAt) {
    public static PaymentDTO from(Payment p, Instant now) {
        boolean expired = !now.isBefore(p.getExpiresAt());
        return new PaymentDTO(p.getId(), p.getOrderId(), p.getState(), p.getCurrency(), p.getAmount(),
                p.getState() == OnlinePaymentState.PENDING && !expired ? p.getPaymentUrl() : null,
                p.getExpiresAt(), expired, p.getPaidAt());
    }
}
