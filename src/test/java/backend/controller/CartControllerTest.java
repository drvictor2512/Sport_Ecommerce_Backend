package backend.controller;

import backend.configure.*;
import backend.dto.cart.*;
import backend.exception.*;
import backend.service.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.math.BigDecimal;
import java.util.List;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(properties = {"app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256",
        "app.jwt.expiration-ms=60000", "app.jwt.refresh-expiration-ms=3600000", "debug=false", "logging.level.root=WARN"})
@ContextConfiguration(classes = {CartController.class, SecurityConfig.class, SecurityErrorHandler.class,
        JwtAuthenticationFilter.class, JwtService.class, GlobalExceptionHandler.class})
class CartControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean CartService carts;
    @MockitoBean TokenSessionService tokens;
    private CartDTO empty() { return new CartDTO(List.of(), 0, 0, BigDecimal.ZERO, false); }

    @Test
    void everyCartEndpointRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/cart")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/cart/items").contentType(MediaType.APPLICATION_JSON).content("{\"productId\":\"p1\",\"quantity\":1}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/cart/items/p1").contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/cart/items/p1")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/cart")).andExpect(status().isUnauthorized());
        verifyNoInteractions(carts);
    }

    @ParameterizedTest
    @ValueSource(strings = {"USER", "ADMIN"})
    void authenticatedUserOrAdminAlwaysUsesOwnJwtSubject(String role) throws Exception {
        when(carts.getCart("owner")).thenReturn(empty());
        mvc.perform(get("/api/cart?userId=victim&cartId=victim").with(user("owner").roles(role)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.items").isEmpty()).andExpect(jsonPath("$.data.checkoutReady").value(false));
        verify(carts).getCart("owner");
        verify(carts, never()).getCart("victim");
    }

    @Test
    void bodyCannotChooseOwnerOrPriceAndWritesReturnCartEnvelope() throws Exception {
        when(carts.addItem(eq("owner"), any())).thenReturn(empty());
        mvc.perform(post("/api/cart/items").with(user("owner").roles("USER")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"p1\",\"quantity\":2,\"userId\":\"victim\",\"price\":0.01,\"total\":0.01}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.statusCode").value(200))
                .andExpect(jsonPath("$.data.itemsTotal").value(0));
        verify(carts).addItem("owner", new AddCartItemRequest("p1", 2));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"quantity\":1}", "{\"productId\":\" \u0020\",\"quantity\":1}",
            "{\"productId\":\"p 1\",\"quantity\":1}", "{\"productId\":\"p1\"}",
            "{\"productId\":\"p1\",\"quantity\":0}", "{\"productId\":\"p1\",\"quantity\":-1}",
            "{\"productId\":\"p1\",\"quantity\":1000}"})
    void invalidAddIs400WithStructuredErrorsBeforeService(String body) throws Exception {
        mvc.perform(post("/api/cart/items").with(user("owner")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors").exists());
        verifyNoInteractions(carts);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"quantity\":1.5}", "{\"quantity\":2147483648}", "{\"quantity\":\"abc\"}", "{"})
    void malformedOrFractionalIntegerIs400BeforeService(String body) throws Exception {
        mvc.perform(put("/api/cart/items/p1").with(user("owner")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(carts);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"quantity\":null}", "{\"quantity\":0}", "{\"quantity\":-1}", "{\"quantity\":1000}"})
    void invalidPutIs400BeforeService(String body) throws Exception {
        mvc.perform(put("/api/cart/items/p1").with(user("owner")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.quantity").exists());
        verifyNoInteractions(carts);
    }

    @Test
    void putAndBothDeletesUseOnlyOwnerAndPathId() throws Exception {
        when(carts.updateItem(eq("owner"), eq("p1"), any())).thenReturn(empty());
        when(carts.removeItem("owner", "p1")).thenReturn(empty());
        when(carts.clearCart("owner")).thenReturn(empty());
        mvc.perform(put("/api/cart/items/p1").with(user("owner")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":3,\"productId\":\"other\",\"userId\":\"victim\"}"))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/cart/items/p1").with(user("owner"))).andExpect(status().isOk());
        mvc.perform(delete("/api/cart").with(user("owner"))).andExpect(status().isOk());
        verify(carts).updateItem("owner", "p1", new UpdateCartItemRequest(3));
        verify(carts).removeItem("owner", "p1");
        verify(carts).clearCart("owner");
    }

    @Test
    void cartConflictAndMissingItemReturnDocumentedStatuses() throws Exception {
        when(carts.addItem(anyString(), any())).thenThrow(new ResourceConflictException("Không đủ kho"));
        when(carts.updateItem(anyString(), anyString(), any())).thenThrow(new ResourceNotFoundException("Không có trong giỏ"));
        mvc.perform(post("/api/cart/items").with(user("owner")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"p1\",\"quantity\":2}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.statusCode").value(409));
        mvc.perform(put("/api/cart/items/p1").with(user("owner")).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":2}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.statusCode").value(404));
    }

    @Test
    void incompleteCartPricesAreNullAndDoNotLeakPersistenceFields() throws Exception {
        var unavailable = new CartItemDTO("missing", 2, null, null, null, null, null,
                backend.model.CartItemAvailability.UNAVAILABLE, "Sản phẩm không khả dụng");
        when(carts.getCart("owner")).thenReturn(new CartDTO(List.of(unavailable), 1, 2, null, false));
        mvc.perform(get("/api/cart").with(user("owner")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.itemsTotal").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.items[0].availability").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.data.items[0].unitPrice").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.checkoutReady").value(false))
                .andExpect(jsonPath("$.data.userId").doesNotExist())
                .andExpect(jsonPath("$.data.version").doesNotExist());
    }
}
