package backend.dto.payment;
import backend.dto.order.OrderDTO;
public record VnpayCheckoutDTO(OrderDTO order, PaymentDTO payment) {}
