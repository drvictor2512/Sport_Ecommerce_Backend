package backend.model;

import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;
import java.math.BigDecimal;

/** Chi tiết đơn hàng nhúng trong Order.items, giữ thông tin sản phẩm tại thời điểm mua. */
public record OrderDetail(String productId, String productName, String imageUrl, int quantity,
        @Field(targetType = FieldType.DECIMAL128) BigDecimal unitPrice,
        @Field(targetType = FieldType.DECIMAL128) BigDecimal subtotal) {}
