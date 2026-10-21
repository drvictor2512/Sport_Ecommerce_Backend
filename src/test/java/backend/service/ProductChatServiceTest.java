package backend.service;

import backend.dto.chat.ProductChatRequest;
import backend.exception.ChatUnavailableException;
import backend.model.Product;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.*;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ProductChatServiceTest {
    private static ValidatorFactory validation;
    private ProductChatAi ai;
    private ProductChatCatalog catalog;
    private ProductChatService service;
    private final ProductChatRequest request = new ProductChatRequest("Giay chay bo duoi 1 trieu", List.of());
    private ProductChatAi.SearchPlan plan;
    private Product product;

    @BeforeAll
    static void openValidation() { validation = Validation.buildDefaultValidatorFactory(); }

    @AfterAll
    static void closeValidation() { validation.close(); }

    @BeforeEach
    void setUp() {
        ai = mock(ProductChatAi.class);
        catalog = mock(ProductChatCatalog.class);
        service = new ProductChatService(ai, catalog, validation.getValidator());
        plan = new ProductChatAi.SearchPlan(true, List.of(), null, List.of("running"), null, new BigDecimal("1000000"));
        product = Product.builder().id("p1").name("Running shoe").brand("Brand")
                .price(new BigDecimal("800000")).stockQuantity(3).imageUrls(List.of("https://example.com/shoe.jpg")).build();
        when(catalog.categories()).thenReturn(List.of(new ProductChatCatalog.CategoryOption("Shoes", "running", "Running")));
        when(ai.plan(any(), anyList())).thenReturn(plan);
        when(catalog.search(eq(plan), isNull())).thenReturn(List.of(product));
        when(catalog.search(eq(plan), notNull())).thenReturn(List.of(product));
        when(ai.answer(any(), anyList())).thenReturn(new ProductChatAi.Answer("Suitable shoe",
                List.of(new ProductChatAi.Choice("p1", "Within budget"))));
    }

    @Test
    void returnsDatabaseProductAndForwardsFollowupHistory() {
        var followup = new ProductChatRequest("Co mau nao re hon?", List.of(
                new ProductChatRequest.Turn(ProductChatRequest.Role.USER, "Tim giay chay bo"),
                new ProductChatRequest.Turn(ProductChatRequest.Role.ASSISTANT, "Running shoe gia 800000 VND")));
        var response = service.chat(followup);
        assertEquals(1, response.products().size());
        assertEquals(product.getPrice(), response.products().getFirst().price());
        assertEquals(product.getImageUrls(), response.products().getFirst().imageUrls());
        verify(ai).plan(eq(followup), anyList());
        verify(ai).answer(eq(followup), anyList());
    }

    @Test
    void rejectsProductIdsNotRetrievedFromCatalog() {
        when(ai.answer(any(), anyList())).thenReturn(new ProductChatAi.Answer("Invented product",
                List.of(new ProductChatAi.Choice("hidden-or-invented", "Cheap"))));
        assertEquals(502, assertThrows(ChatUnavailableException.class, () -> service.chat(request)).getStatus());
        verify(catalog, never()).search(eq(plan), notNull());
    }

    @Test
    void noMatchesDoesNotAskAiToInventSuggestions() {
        when(catalog.search(plan, null)).thenReturn(List.of());
        assertTrue(service.chat(request).products().isEmpty());
        verify(ai, never()).answer(any(), anyList());
    }

    @Test
    void noLongerAvailableProductDoesNotReachResponse() {
        when(catalog.search(eq(plan), notNull())).thenReturn(List.of());
        var response = service.chat(request);
        assertTrue(response.products().isEmpty());
        assertNotEquals("Suitable shoe", response.reply());
    }

    @Test
    void priceChangeDoesNotReturnAdviceBasedOnOldPrice() {
        Product changed = new Product();
        org.springframework.beans.BeanUtils.copyProperties(product, changed);
        changed.setPrice(new BigDecimal("900000"));
        when(catalog.search(eq(plan), notNull())).thenReturn(List.of(changed));
        var response = service.chat(request);
        assertTrue(response.products().isEmpty());
        assertNotEquals("Suitable shoe", response.reply());
    }

    @Test
    void invalidModelFiltersFailClosed() {
        when(ai.plan(any(), anyList())).thenReturn(new ProductChatAi.SearchPlan(true, List.of(), null,
                List.of("invented-category"), null, null));
        assertEquals(502, assertThrows(ChatUnavailableException.class, () -> service.chat(request)).getStatus());
        verify(catalog, never()).search(any(), any());
    }

    @Test
    void reversedBudgetAsksForClarification() {
        when(ai.plan(any(), anyList())).thenReturn(new ProductChatAi.SearchPlan(true, List.of(), null,
                List.of(), new BigDecimal("1000000"), new BigDecimal("500000")));
        assertTrue(service.chat(request).products().isEmpty());
        verify(catalog, never()).search(any(), any());
    }

    @Test
    void inputLimitsAreEnforcedBeforeProviderCall() {
        assertThrows(jakarta.validation.ConstraintViolationException.class,
                () -> service.chat(new ProductChatRequest(" ", null)));
        assertThrows(jakarta.validation.ConstraintViolationException.class,
                () -> service.chat(new ProductChatRequest("hello", Collections.nCopies(9,
                        new ProductChatRequest.Turn(ProductChatRequest.Role.USER, "hello")))));
        verifyNoInteractions(ai, catalog);
    }

    @Test
    void missingKeyDoesNotReadDatabase() {
        doThrow(new ChatUnavailableException(503)).when(ai).requireReady();
        assertEquals(503, assertThrows(ChatUnavailableException.class, () -> service.chat(request)).getStatus());
        verifyNoInteractions(catalog);
    }
}
