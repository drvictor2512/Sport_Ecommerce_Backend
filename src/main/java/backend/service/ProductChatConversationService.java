package backend.service;

import backend.dto.chat.ProductChatRequest;
import backend.dto.chat.ProductChatResponse;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;

@Service
public class ProductChatConversationService {
    private final ProductChatService chat;
    private final ChatHistoryService history;
    private final Validator validator;

    public ProductChatConversationService(ProductChatService chat, ChatHistoryService history, Validator validator) {
        this.chat = chat;
        this.history = history;
        this.validator = validator;
    }

    public ProductChatResponse chat(ProductChatRequest request, String userId) {
        if (request == null) throw new IllegalArgumentException("Thiếu câu hỏi");
        var errors = validator.validate(request);
        if (!errors.isEmpty()) throw new ConstraintViolationException(errors);
        if (userId == null) return chat.chat(request);
        // Authenticated history comes from this account's DB records, not client-supplied turns.
        var effective = new ProductChatRequest(request.message(), history.recent(userId));
        ProductChatResponse response = chat.chat(effective);
        history.appendExchange(userId, request.message(), response.reply(), response.products());
        return response;
    }
}
