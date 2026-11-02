package backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.List;
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "ai_chat_histories")
public class AiChatHistory {
    @Id
    private String id;

    private String userId;
    private String sender;
    private String message;
    private LocalDateTime createdAt;
    private List<SuggestedProduct> products;

    /** Catalog snapshot shown with this specific answer, preserved across history reloads. */
    public record SuggestedProduct(String id, String name, String brand, BigDecimal price,
                                   int stockQuantity, List<String> imageUrls, String reason) {}
}
