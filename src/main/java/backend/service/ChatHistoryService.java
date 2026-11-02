package backend.service;

import backend.dto.chat.*;
import backend.dto.common.PageResponse;
import backend.model.AiChatHistory;
import backend.util.ActorValidation;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.*;
import java.util.*;

@Service
public class ChatHistoryService {
    private final MongoTemplate mongo;
    private final OrderTransactions transactions;
    private final Clock clock;

    public ChatHistoryService(MongoTemplate mongo, OrderTransactions transactions, Clock clock) {
        this.mongo = mongo;
        this.transactions = transactions;
        this.clock = clock;
    }

    public List<ProductChatRequest.Turn> recent(String userId) {
        var messages = mongo.find(ownerQuery(userId).with(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")))
                .limit(8), AiChatHistory.class);
        List<ProductChatRequest.Turn> turns = new ArrayList<>();
        for (AiChatHistory message : messages) {
            if (message.getMessage() == null || message.getMessage().isBlank() || message.getMessage().length() > 4000)
                continue;
            if ("USER".equals(message.getSender()))
                turns.add(new ProductChatRequest.Turn(ProductChatRequest.Role.USER, message.getMessage()));
            else if ("ASSISTANT".equals(message.getSender()))
                turns.add(new ProductChatRequest.Turn(ProductChatRequest.Role.ASSISTANT, message.getMessage()));
        }
        Collections.reverse(turns);
        return List.copyOf(turns);
    }

    public PageResponse<ChatHistoryDTO> list(String userId, ChatHistoryRequest request) {
        if (request == null) throw new IllegalArgumentException("Thiếu thông số phân trang");
        var pageable = request.toPageable();
        Query owner = ownerQuery(userId);
        long total = mongo.count(owner, AiChatHistory.class);
        var messages = mongo.find(Query.of(owner).with(pageable), AiChatHistory.class).stream()
                .map(ChatHistoryDTO::from).toList();
        return PageResponse.from(new PageImpl<>(messages, pageable, total));
    }

    public void appendExchange(String userId, String question, String reply) {
        appendExchange(userId, question, reply, List.of());
    }

    public void appendExchange(String userId, String question, String reply, List<ProductChatResponse.Suggestion> products) {
        ActorValidation.requireActor(userId);
        LocalDateTime time = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        String turnId = UUID.randomUUID().toString();
        // The suffix keeps the question before its answer when timestamps are identical.
        AiChatHistory user = AiChatHistory.builder().id(turnId + "-0").userId(userId)
                .sender("USER").message(question).createdAt(time).build();
        AiChatHistory assistant = AiChatHistory.builder().id(turnId + "-1").userId(userId)
                .sender("ASSISTANT").message(reply).createdAt(time)
                .products(products == null ? List.of() : products.stream().map(p -> new AiChatHistory.SuggestedProduct(
                        p.id(), p.name(), p.brand(), p.price(), p.stockQuantity(),
                        p.imageUrls() == null ? List.of() : List.copyOf(p.imageUrls()), p.reason())).toList()).build();
        // Both messages commit together; no provider call is made inside this transaction.
        transactions.execute(ops -> {
            ops.insert(user);
            ops.insert(assistant);
            return null;
        });
    }

    private Query ownerQuery(String userId) {
        ActorValidation.requireActor(userId);
        return Query.query(Criteria.where("userId").is(userId)).maxTime(Duration.ofSeconds(3));
    }
}
