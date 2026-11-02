package backend.service;

import backend.dto.chat.ChatHistoryRequest;
import backend.dto.chat.ProductChatRequest;
import backend.dto.chat.ProductChatResponse;
import backend.dto.chat.ChatHistoryDTO;
import backend.model.AiChatHistory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChatHistoryServiceTest {
    private MongoTemplate mongo;
    private MongoOperations writes;
    private ChatHistoryService service;
    private static final Instant NOW = Instant.parse("2026-10-28T09:00:00Z");

    @BeforeEach
    void setUp() {
        mongo = mock(MongoTemplate.class);
        writes = mock(MongoOperations.class);
        var transactions = new OrderTransactions(mongo) {
            @Override
            public <T> T execute(Function<MongoOperations, T> work) { return work.apply(writes); }
        };
        service = new ChatHistoryService(mongo, transactions, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void savesQuestionAndAnswerWithOwnerAndOrderedIds() {
        service.appendExchange("buyer", "Question", "Answer");
        var capture = ArgumentCaptor.forClass(AiChatHistory.class);
        verify(writes, times(2)).insert(capture.capture());
        var question = capture.getAllValues().getFirst();
        var answer = capture.getAllValues().getLast();
        assertEquals("buyer", question.getUserId());
        assertEquals("buyer", answer.getUserId());
        assertEquals("USER", question.getSender());
        assertEquals("ASSISTANT", answer.getSender());
        assertEquals("Question", question.getMessage());
        assertEquals("Answer", answer.getMessage());
        assertEquals(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC), question.getCreatedAt());
        assertTrue(question.getId().compareTo(answer.getId()) < 0);
    }

    @Test
    void suggestionsSurviveSavingAndReloadingHistory() {
        var product = new ProductChatResponse.Suggestion("ball", "Match ball", "Sport", new BigDecimal("250000"),
                9, List.of("https://example.com/ball.jpg"), "Fits the requested budget");
        service.appendExchange("buyer", "A ball over 200k?", "Here are the products", List.of(product));
        var capture = ArgumentCaptor.forClass(AiChatHistory.class);
        verify(writes, times(2)).insert(capture.capture());
        var question = capture.getAllValues().getFirst();
        var answer = capture.getAllValues().getLast();
        when(mongo.count(any(Query.class), eq(AiChatHistory.class))).thenReturn(2L);
        when(mongo.find(any(Query.class), eq(AiChatHistory.class))).thenReturn(List.of(answer, question));
        var restored = service.list("buyer", new ChatHistoryRequest());
        assertEquals(List.of(product), restored.content().getFirst().products());
        assertTrue(restored.content().getLast().products().isEmpty());
        assertEquals("buyer", answer.getUserId());
    }

    @Test
    void oldTextOnlyHistoryRemainsReadable() {
        var old = AiChatHistory.builder().id("old").sender("ASSISTANT").message("Old answer").build();
        assertEquals(List.of(), ChatHistoryDTO.from(old).products());
    }

    @Test
    void recentMemoryIsOwnerScopedBoundedAndChronological() {
        when(mongo.find(any(Query.class), eq(AiChatHistory.class))).thenReturn(List.of(
                AiChatHistory.builder().sender("ASSISTANT").message("Answer").build(),
                AiChatHistory.builder().sender("USER").message("Question").build()));
        var turns = service.recent("buyer");
        assertEquals(ProductChatRequest.Role.USER, turns.getFirst().role());
        assertEquals("Answer", turns.getLast().content());
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(AiChatHistory.class));
        assertEquals("buyer", query.getValue().getQueryObject().get("userId"));
        assertEquals(8, query.getValue().getLimit());
    }

    @Test
    void historyListUsesSameOwnerFilterForCountAndPage() {
        when(mongo.count(any(Query.class), eq(AiChatHistory.class))).thenReturn(4L);
        when(mongo.find(any(Query.class), eq(AiChatHistory.class))).thenReturn(List.of());
        var request = new ChatHistoryRequest();
        request.setSize(2);
        var response = service.list("buyer", request);
        assertEquals(4, response.totalElements());
        var count = ArgumentCaptor.forClass(Query.class);
        var page = ArgumentCaptor.forClass(Query.class);
        verify(mongo).count(count.capture(), eq(AiChatHistory.class));
        verify(mongo).find(page.capture(), eq(AiChatHistory.class));
        assertEquals("buyer", count.getValue().getQueryObject().get("userId"));
        assertEquals(count.getValue().getQueryObject(), page.getValue().getQueryObject());
        assertEquals(0, count.getValue().getLimit());
        assertEquals(2, page.getValue().getLimit());
    }
}
