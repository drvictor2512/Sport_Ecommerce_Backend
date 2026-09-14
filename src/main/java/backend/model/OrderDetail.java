package backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "order_details")
public class OrderDetail {

    @Id
    private String id;

    private String orderId;
    private String productId;

    private int quantity;
    private BigDecimal unitPrice;
}
