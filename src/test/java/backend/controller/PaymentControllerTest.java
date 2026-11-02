package backend.controller;

import backend.configure.*;
import backend.dto.payment.*;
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

@WebMvcTest(properties={"app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256","app.jwt.expiration-ms=60000", "app.jwt.refresh-expiration-ms=3600000","logging.level.root=WARN"})
@ContextConfiguration(classes={PaymentController.class,VnpayCallbackController.class,SecurityConfig.class,SecurityErrorHandler.class,JwtAuthenticationFilter.class,JwtService.class,GlobalExceptionHandler.class})
class PaymentControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean PaymentService payments;
    @MockitoBean TokenSessionService tokens;
    private final String body="{\"cartVersion\":0,\"recipient\":{\"name\":\"Buyer\",\"phone\":\"0901234567\",\"address\":\"Test address\"}}";
    private PaymentDTO payment(){return new PaymentDTO("VPabc","vnp_abc",OnlinePaymentState.PENDING,"VND",new BigDecimal("130001"),"https://sandbox.vnpayment.vn/test",Instant.EPOCH,false,null);}
    private OrderDTO order(){return new OrderDTO("vnp_abc","VNPAY-abc",OrderStatus.PENDING,PaymentStatus.UNPAID,"VNPAY","VND",new ShippingRecipient("Buyer","0901234567","Test address"),List.of(),null,BigDecimal.ONE,BigDecimal.ZERO,new BigDecimal("30000"),new BigDecimal("30001"),Instant.EPOCH,Instant.EPOCH,List.of());}
    @Test void anonymousCannotCheckoutOrReadStatus() throws Exception {
        mvc.perform(post("/api/orders/checkout/vnpay").header("Idempotency-Key","intent").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/payments/VPabc")).andExpect(status().isUnauthorized());
        verifyNoInteractions(payments);
    }
    @Test void checkoutUsesJwtRemoteAddrAndIgnoresSpoofedProxyAndMoney() throws Exception {
        when(payments.checkout(eq("owner"),eq("intent"),any(),eq("127.0.0.1"))).thenReturn(new PaymentService.CheckoutResult(new VnpayCheckoutDTO(order(),payment()),false))
                .thenReturn(new PaymentService.CheckoutResult(new VnpayCheckoutDTO(order(),payment()),true));
        String forged=body.substring(0,body.length()-1)+",\"userId\":\"victim\",\"amount\":1,\"paymentStatus\":\"PAID\"}";
        mvc.perform(post("/api/orders/checkout/vnpay").with(user("owner")).header("Idempotency-Key","intent").header("X-Forwarded-For","8.8.8.8")
                .contentType(MediaType.APPLICATION_JSON).content(forged)).andExpect(status().isCreated()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.data.order.paymentStatus").value("UNPAID")).andExpect(jsonPath("$.data.payment.amount").value(130001));
        mvc.perform(post("/api/orders/checkout/vnpay").with(user("owner")).header("Idempotency-Key","intent").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());verify(payments,times(2)).checkout(eq("owner"),eq("intent"),any(),eq("127.0.0.1"));
    }
    @ParameterizedTest @ValueSource(strings={"{}","{\"cartVersion\":-1}","{\"cartVersion\":0,\"recipient\":null}"})
    void invalidCheckoutBodyFailsBeforeService(String bad) throws Exception {
        mvc.perform(post("/api/orders/checkout/vnpay").with(user("u")).header("Idempotency-Key","intent").contentType(MediaType.APPLICATION_JSON).content(bad))
                .andExpect(status().isBadRequest());verifyNoInteractions(payments);
    }
    @Test void idempotencyHeaderIsRequired() throws Exception {
        mvc.perform(post("/api/orders/checkout/vnpay").with(user("u")).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());verifyNoInteractions(payments);
    }
    @ParameterizedTest @ValueSource(strings={"00","02","01","04","97","99"})
    void publicIpnReturnsExactProviderJsonWithoutApiResponse(String code) throws Exception {
        when(payments.ipn(any())).thenReturn(new VnpayIpnResponse(code,"Result"));
        mvc.perform(get("/api/payments/vnpay/ipn").param("vnp_TxnRef","VPabc")).andExpect(status().isOk())
                .andExpect(jsonPath("$.RspCode").value(code)).andExpect(jsonPath("$.Message").value("Result"))
                .andExpect(jsonPath("$.statusCode").doesNotExist()).andExpect(jsonPath("$.data").doesNotExist());
    }
    @Test void browserReturnIsPublicAndUsesReadOnlyServiceMethod() throws Exception {
        when(payments.browserReturn(any())).thenReturn(new VnpayReturnDTO("VPabc","00","00","Advisory only"));
        mvc.perform(get("/api/payments/vnpay/return").param("vnp_ResponseCode","00")).andExpect(status().isOk()).andExpect(jsonPath("$.data.message").value("Advisory only"));
        verify(payments).browserReturn(any());verify(payments,never()).ipn(any());
    }
    @Test void publicCallbackPermissionDoesNotOpenOtherPathsOrPostMethod() throws Exception {
        mvc.perform(get("/api/payments/vnpay/anything")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/payments/vnpay/ipn")).andExpect(status().isUnauthorized());verifyNoInteractions(payments);
    }
    @Test void getUsesOwnerAndAdminAuthority() throws Exception {
        when(payments.get("owner","VPabc",false)).thenReturn(payment());when(payments.get("admin","VPabc",true)).thenReturn(payment());
        mvc.perform(get("/api/payments/VPabc").with(user("owner").roles("USER"))).andExpect(status().isOk());
        mvc.perform(get("/api/payments/VPabc").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());verify(payments).get("owner","VPabc",false);verify(payments).get("admin","VPabc",true);
    }
}
