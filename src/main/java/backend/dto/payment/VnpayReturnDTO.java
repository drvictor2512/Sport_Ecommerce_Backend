package backend.dto.payment;

/** Advisory browser result only; never exposes order/recipient or declares an order paid. */
public record VnpayReturnDTO(String paymentId, String responseCode, String transactionStatus,
                             String message) {}
