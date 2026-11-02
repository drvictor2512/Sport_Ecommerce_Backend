package backend.model;

import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;
import java.math.BigDecimal;
import java.util.Objects;

/** Chi tiết đơn hàng nhúng trong Order.items, giữ thông tin sản phẩm tại thời điểm mua. */
public class OrderDetail {
    private final String productId, productName, imageUrl;
    private final int quantity;
    @Field(targetType = FieldType.DECIMAL128) private final BigDecimal unitPrice;
    @Field(targetType = FieldType.DECIMAL128) private final BigDecimal subtotal;
    public OrderDetail(String productId, String productName, String imageUrl, int quantity, BigDecimal unitPrice, BigDecimal subtotal) {
        this.productId = productId; this.productName = productName; this.imageUrl = imageUrl;
        this.quantity = quantity; this.unitPrice = unitPrice; this.subtotal = subtotal;
    }
    public String productId() { return productId; }
    public String productName() { return productName; }
    public String imageUrl() { return imageUrl; }
    public int quantity() { return quantity; }
    public BigDecimal unitPrice() { return unitPrice; }
    public BigDecimal subtotal() { return subtotal; }
    public String getProductId() { return productId; }
    public String getProductName() { return productName; }
    public String getImageUrl() { return imageUrl; }
    public int getQuantity() { return quantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getSubtotal() { return subtotal; }
    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof OrderDetail that)) return false;
        return quantity == that.quantity && Objects.equals(productId, that.productId) && Objects.equals(productName, that.productName)
                && Objects.equals(imageUrl, that.imageUrl) && Objects.equals(unitPrice, that.unitPrice) && Objects.equals(subtotal, that.subtotal);
    }
    @Override public int hashCode() { return Objects.hash(productId, productName, imageUrl, quantity, unitPrice, subtotal); }
}
