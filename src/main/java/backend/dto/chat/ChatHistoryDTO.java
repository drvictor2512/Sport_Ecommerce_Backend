package backend.dto.chat;

import backend.model.AiChatHistory;
import java.time.LocalDateTime;

public record ChatHistoryDTO(String id, String sender, String message, LocalDateTime createdAt) {
    public static ChatHistoryDTO from(AiChatHistory message) {
        return new ChatHistoryDTO(message.getId(), message.getSender(), message.getMessage(), message.getCreatedAt());
    }
}
