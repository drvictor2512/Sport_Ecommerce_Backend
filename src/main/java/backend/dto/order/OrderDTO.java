package backend.dto.order;

import backend.model.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderDTO(String id, String orderCode, OrderStatus status, PaymentStatus paymentStatus,
        String paymentMethod, String currency, ShippingRecipient recipient, List<OrderItemSnapshot> items,
        OrderCouponSnapshot coupon, BigDecimal itemsTotal, BigDecimal discountAmount, BigDecimal shippingFee,
        BigDecimal grandTotal, Instant createdAt, Instant updatedAt, List<OrderStatusEvent> history) {
    public static OrderDTO from(Order o) {
        return new OrderDTO(o.getId(), o.getOrderCode(), o.getStatus(), o.getPaymentStatus(), o.getPaymentMethod(),
                o.getCurrency(), o.getRecipient(), List.copyOf(o.getItems()), o.getCoupon(), o.getItemsTotal(),
                o.getDiscountAmount(), o.getShippingFee(), o.getGrandTotal(), o.getCreatedAt(), o.getUpdatedAt(), List.copyOf(o.getHistory()));
    }
}
