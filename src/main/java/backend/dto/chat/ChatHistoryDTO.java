package backend.dto.chat;

import backend.model.AiChatHistory;
import java.time.LocalDateTime;
import java.util.List;

public record ChatHistoryDTO(String id, String sender, String message, LocalDateTime createdAt,
                             List<ProductChatResponse.Suggestion> products) {
    public static ChatHistoryDTO from(AiChatHistory message) {
        List<ProductChatResponse.Suggestion> products = !"ASSISTANT".equals(message.getSender()) || message.getProducts() == null
                ? List.of() : message.getProducts().stream().map(p -> new ProductChatResponse.Suggestion(
                        p.id(), p.name(), p.brand(), p.price(), p.stockQuantity(),
                        p.imageUrls() == null ? List.of() : List.copyOf(p.imageUrls()), p.reason())).toList();
        return new ChatHistoryDTO(message.getId(), message.getSender(), message.getMessage(), message.getCreatedAt(), products);
    }
}
