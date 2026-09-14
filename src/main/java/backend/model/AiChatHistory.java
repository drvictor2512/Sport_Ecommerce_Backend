package backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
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
}
