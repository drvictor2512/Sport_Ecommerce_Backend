package backend.dto.chat;

import java.math.BigDecimal;
import java.util.List;

public record ProductChatResponse(String reply, List<Suggestion> products) {
    public record Suggestion(String id, String name, String brand, BigDecimal price,
                             int stockQuantity, List<String> imageUrls, String reason) {}
}
