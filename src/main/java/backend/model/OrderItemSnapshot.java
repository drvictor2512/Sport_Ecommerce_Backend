package backend.model;

import java.math.BigDecimal;

/** Compatibility name for the immutable item snapshot embedded in a new order. */
public final class OrderItemSnapshot extends OrderDetail {
    public OrderItemSnapshot(String productId, String productName, String imageUrl, int quantity,
                             BigDecimal unitPrice, BigDecimal subtotal) {
        super(productId, productName, imageUrl, quantity, unitPrice, subtotal);
    }
}
