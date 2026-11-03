package backend.service;

import backend.dto.chat.ProductChatRequest;
import backend.exception.ChatUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProductChatAiTest {
    @Test
    void springAiConvertsProviderJsonToSemanticIntentAndAnswer() {
        ChatModel model = mock(ChatModel.class);
        when(model.getOptions()).thenReturn(org.springframework.ai.chat.prompt.ChatOptions.builder().build());
        when(model.call(any(Prompt.class))).thenReturn(response("""
                {"productSearch":true,"semanticQuery":"Nike running shoes for daily exercise under one million","brand":"Nike",
                "subCategoryIds":[],"minPrice":null,"maxPrice":1000000}
                """), response("""
                {"reply":"A suitable shoe","recommendations":[{"productId":"p1","reason":"Within budget"}]}
                """));
        var factory = new StaticListableBeanFactory();
        factory.addBean("productChatClient", ChatClient.create(model));
        var ai = new ProductChatAi(factory.getBeanProvider(ChatClient.class), JsonMapper.builder().build());
        var request = new ProductChatRequest("Nike running under 1 million", null);
        var intent = ai.interpretIntent(request, List.of());
        assertEquals(new BigDecimal("1000000"), intent.maxPrice());
        assertEquals("Nike running shoes for daily exercise under one million", intent.semanticQuery());
        var answer = ai.answer(request, List.of(new ProductChatCatalog.Candidate("p1", "Running shoe", "Nike",
                new BigDecimal("800000"), 2, "Shoes", "Running", "For running")));
        assertEquals("p1", answer.recommendations().getFirst().productId());
        verify(model, times(2)).call(any(Prompt.class));
    }

    @Test
    void upstreamErrorsDoNotExposeSecretsOrProviderBody() {
        ChatModel model = mock(ChatModel.class);
        when(model.getOptions()).thenReturn(org.springframework.ai.chat.prompt.ChatOptions.builder().build());
        when(model.call(any(Prompt.class))).thenThrow(new IllegalStateException("secret upstream response"));
        var factory = new StaticListableBeanFactory();
        factory.addBean("productChatClient", ChatClient.create(model));
        var ai = new ProductChatAi(factory.getBeanProvider(ChatClient.class), JsonMapper.builder().build());
        var error = assertThrows(ChatUnavailableException.class,
                () -> ai.interpretIntent(new ProductChatRequest("hello", null), List.of()));
        assertEquals(502, error.getStatus());
        assertFalse(error.getMessage().contains("secret"));
        assertNull(error.getCause());
        verify(model).call(any(Prompt.class));
    }

    private ChatResponse response(String json) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(json))));
    }
}
