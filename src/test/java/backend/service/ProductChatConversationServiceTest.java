package backend.service;

import backend.dto.chat.*;
import backend.exception.ChatUnavailableException;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.*;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProductChatConversationServiceTest {
    private static ValidatorFactory validation;
    private ProductChatService ai;
    private ChatHistoryService history;
    private ProductChatConversationService service;
    private final ProductChatResponse answer = new ProductChatResponse("Answer", List.of());

    @BeforeAll
    static void initValidation() { validation = Validation.buildDefaultValidatorFactory(); }
    @AfterAll
    static void closeValidation() { validation.close(); }

    @BeforeEach
    void setUp() {
        ai = mock(ProductChatService.class);
        history = mock(ChatHistoryService.class);
        service = new ProductChatConversationService(ai, history, validation.getValidator());
        when(ai.chat(any())).thenReturn(answer);
    }

    @Test
    void guestUsesClientHistoryWithoutReadingOrSavingDb() {
        var request = new ProductChatRequest("Cheaper?", List.of(
                new ProductChatRequest.Turn(ProductChatRequest.Role.USER, "Running shoes")));
        assertSame(answer, service.chat(request, null));
        verify(ai).chat(request);
        verifyNoInteractions(history);
    }

    @Test
    void accountUsesOnlyItsDbHistoryAndSavesSuccessfulExchange() {
        var saved = List.of(new ProductChatRequest.Turn(ProductChatRequest.Role.USER, "My saved question"));
        when(history.recent("buyer")).thenReturn(saved);
        var request = new ProductChatRequest("Cheaper?", List.of(
                new ProductChatRequest.Turn(ProductChatRequest.Role.ASSISTANT, "Untrusted local history")));
        assertSame(answer, service.chat(request, "buyer"));
        verify(ai).chat(new ProductChatRequest("Cheaper?", saved));
        verify(history).appendExchange("buyer", "Cheaper?", "Answer", answer.products());
    }

    @Test
    void aiFailureDoesNotSaveAnIncompleteExchange() {
        when(history.recent("buyer")).thenReturn(List.of());
        when(ai.chat(any())).thenThrow(new ChatUnavailableException(502));
        assertThrows(ChatUnavailableException.class,
                () -> service.chat(new ProductChatRequest("Hello", null), "buyer"));
        verify(history, never()).appendExchange(any(), any(), any(), any());
    }
}
