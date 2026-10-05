package backend.model;

import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;
import java.math.BigDecimal;

public record OrderItemSnapshot(String productId, String productName, String imageUrl, int quantity,
        @Field(targetType = FieldType.DECIMAL128) BigDecimal unitPrice,
        @Field(targetType = FieldType.DECIMAL128) BigDecimal subtotal) {}
