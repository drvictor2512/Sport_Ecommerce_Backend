package backend.controller;

import backend.configure.*;
import backend.dto.order.*;
import backend.exception.*;
import backend.model.*;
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
import java.time.Instant;
import java.util.List;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(properties = {"app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256", "app.jwt.expiration-ms=60000",
        "app.jwt.refresh-expiration-ms=3600000", "debug=false", "logging.level.root=WARN", "app.cors.allowed-origins=http://localhost:3000"})
@ContextConfiguration(classes = {OrderController.class, AdminOrderController.class, SecurityConfig.class, SecurityErrorHandler.class,
        JwtAuthenticationFilter.class, JwtService.class, GlobalExceptionHandler.class})
class OrderControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean OrderService orders;
    @MockitoBean TokenSessionService tokens;
    private final String valid = "{\"cartVersion\":0,\"recipient\":{\"name\":\"Buyer\",\"phone\":\"0901234567\",\"address\":\"Test address\"}}";
    private OrderDTO dto() { return new OrderDTO("cod_id", "COD-id", OrderStatus.PENDING, PaymentStatus.UNPAID, "COD", "VND",
            new ShippingRecipient("Buyer", "0901234567", "Test address"), List.of(), null, BigDecimal.TEN, BigDecimal.ZERO,
            new BigDecimal("30000"), new BigDecimal("30010"), Instant.EPOCH, Instant.EPOCH, List.of()); }
    @Test
    void anonymousCannotAccessOrderRoutes() throws Exception {
        mvc.perform(post("/api/orders/checkout").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(valid)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/orders/x")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/orders/x/cancel")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/orders")).andExpect(status().isUnauthorized());
        verifyNoInteractions(orders);
    }
    @Test
    void ordinaryUserCannotWriteAdminStatusOrReadAdminList() throws Exception {
        mvc.perform(get("/api/admin/orders").with(user("u").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(put("/api/admin/orders/x/status").with(user("u").roles("USER"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"COMPLETED\"}")).andExpect(status().isForbidden());
        verifyNoInteractions(orders);
    }
    @Test
    void checkoutUsesJwtSubjectAndReturns201Or200WithoutInternalIdempotencyFields() throws Exception {
        when(orders.checkout(eq("owner"), eq("intent"), any())).thenReturn(new OrderService.CheckoutResult(dto(), false))
                .thenReturn(new OrderService.CheckoutResult(dto(), true));
        String forged = valid.substring(0, valid.length() - 1) + ",\"userId\":\"victim\",\"grandTotal\":0,\"shippingFee\":0,\"paymentStatus\":\"PAID\"}";
        mvc.perform(post("/api/orders/checkout").with(user("owner").roles("USER")).header("Idempotency-Key", "intent")
                .contentType(MediaType.APPLICATION_JSON).content(forged)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.statusCode").value(201)).andExpect(jsonPath("$.data.grandTotal").value(30010))
                .andExpect(jsonPath("$.data.paymentStatus").value("UNPAID"))
                .andExpect(jsonPath("$.data.idempotencyKey").doesNotExist()).andExpect(jsonPath("$.data.requestHash").doesNotExist());
        mvc.perform(post("/api/orders/checkout").with(user("owner")).header("Idempotency-Key", "intent")
                .contentType(MediaType.APPLICATION_JSON).content(valid)).andExpect(status().isOk()).andExpect(jsonPath("$.statusCode").value(200));
        verify(orders, times(2)).checkout(eq("owner"), eq("intent"), any());
        verify(orders, never()).checkout(eq("victim"), any(), any());
    }
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"cartVersion\":-1,\"recipient\":{\"name\":\"Buyer\",\"phone\":\"0901234567\",\"address\":\"Test\"}}",
            "{\"cartVersion\":0,\"recipient\":null}", "{\"cartVersion\":0,\"recipient\":{\"name\":\" \",\"phone\":\"0901234567\",\"address\":\"Test\"}}",
            "{\"cartVersion\":0,\"recipient\":{\"name\":\"Buyer\",\"phone\":\"abc\",\"address\":\"Test\"}}"})
    void invalidBodyStopsBeforeService(String body) throws Exception {
        mvc.perform(post("/api/orders/checkout").with(user("owner")).header("Idempotency-Key", "intent")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest()); verifyNoInteractions(orders);
    }
    @Test
    void missingIdempotencyHeaderIs400() throws Exception {
        mvc.perform(post("/api/orders/checkout").with(user("owner")).contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isBadRequest()); verifyNoInteractions(orders);
    }
    @ParameterizedTest
    @ValueSource(strings = {"USER", "ADMIN"})
    void customerNamespaceListAndCancelNeverEscalateToAdmin(String role) throws Exception {
        when(orders.cancel("owner", "id", false)).thenReturn(dto());
        mvc.perform(post("/api/orders/id/cancel").with(user("owner").roles(role))).andExpect(status().isOk());
        mvc.perform(get("/api/orders?userId=victim").with(user("owner").roles(role))).andExpect(status().isOk());
        verify(orders).cancel("owner", "id", false); verify(orders).list(eq("owner"), eq(false), any());
    }
    @Test
    void detailAllowsAdminButOtherUsersGet404FromOwnershipGuard() throws Exception {
        when(orders.get("owner", "id", false)).thenReturn(dto());
        when(orders.get("admin", "id", true)).thenReturn(dto());
        when(orders.get("other", "id", false)).thenThrow(new ResourceNotFoundException("Not found"));
        mvc.perform(get("/api/orders/id").with(user("owner"))).andExpect(status().isOk());
        mvc.perform(get("/api/orders/id").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
        mvc.perform(get("/api/orders/id").with(user("other"))).andExpect(status().isNotFound());
    }
    @ParameterizedTest
    @ValueSource(strings = {"status=WRONG", "page=-1", "size=0", "size=101", "page=10001"})
    void invalidListQueryIs400(String query) throws Exception {
        mvc.perform(get("/api/orders?" + query).with(user("owner"))).andExpect(status().isBadRequest()); verifyNoInteractions(orders);
    }
    @Test
    void adminTransitionBindsActorAndMissingOrUnknownStatusIs400() throws Exception {
        when(orders.changeStatus("admin", "id", OrderStatus.CONFIRMED, true)).thenReturn(dto());
        mvc.perform(put("/api/admin/orders/id/status").with(user("admin").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CONFIRMED\"}")).andExpect(status().isOk());
        verify(orders).changeStatus("admin", "id", OrderStatus.CONFIRMED, true);
        mvc.perform(put("/api/admin/orders/id/status").with(user("admin").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/admin/orders/id/status").with(user("admin").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"INVALID\"}")).andExpect(status().isBadRequest());
    }
    @Test
    void browserPreflightAllowsIdempotencyKeyOnlyForConfiguredOrigin() throws Exception {
        mvc.perform(options("/api/orders/checkout").header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "POST").header("Access-Control-Request-Headers", "content-type,idempotency-key"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Headers", org.hamcrest.Matchers.containsString("idempotency-key")));
        mvc.perform(options("/api/orders/checkout").header("Origin", "http://untrusted.example")
                .header("Access-Control-Request-Method", "POST")).andExpect(status().isForbidden());
    }
}
