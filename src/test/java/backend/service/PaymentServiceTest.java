package backend.service;

import backend.configure.VnpayProperties;
import backend.model.*;
import com.mongodb.client.result.UpdateResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.util.LinkedMultiValueMap;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PaymentServiceTest {
    private static final String PAYMENT_ID = "VP" + "a".repeat(64);
    private static final String SECRET = "test-secret";
    private static final Instant NOW = Instant.parse("2026-10-21T09:00:00Z");
    private static final java.time.Duration GRACE = java.time.Duration.ofMinutes(10);
    private final MongoOperations ops = mock(MongoOperations.class);
    private final OrderService orders = mock(OrderService.class);
    private PaymentService service;
    private Order order;
    private Payment payment;

    @BeforeEach
    void setUp() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        OrderTransactions transactions = new OrderTransactions(mongo) {
            @Override
            public <T> T execute(Function<MongoOperations, T> work) {
                return work.apply(ops);
            }
        };
        VnpayGateway gateway = new VnpayGateway(new VnpayProperties("TEST1234", SECRET,
                VnpayProperties.SANDBOX_PAYMENT_URL, "http://localhost:8080/api/payments/vnpay/return", 15, 10));
        service = new PaymentService(mongo, transactions, orders, gateway, Clock.fixed(NOW, ZoneOffset.UTC));
        payment = Payment.builder().id(PAYMENT_ID).version(0L).schemaVersion(1)
                .orderId("vnp_" + "a".repeat(64)).userId("buyer").merchant("TEST1234").currency("VND")
                .amount(new BigDecimal("100000")).state(OnlinePaymentState.PENDING)
                .createdAt(NOW.minusSeconds(60)).build();
        order = Order.builder().id(payment.getOrderId()).userId("buyer").paymentMethod("VNPAY")
                .currency("VND").grandTotal(payment.getAmount()).version(0L)
                .status(OrderStatus.PENDING).paymentStatus(PaymentStatus.UNPAID).build();
        when(ops.findOne(any(Query.class), eq(Payment.class))).thenReturn(payment);
        when(ops.findOne(any(Query.class), eq(Order.class))).thenReturn(order);
        when(ops.updateFirst(any(Query.class), any(Update.class), eq(Payment.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));
    }

    @Test
    void signedSuccessMarksOrderPaidThroughIpn() {
        var parameters = callback("00", "00");
        parameters.set("vnp_TransactionNo", "123456");
        parameters.set("vnp_PayDate", "20261021160000");
        Map<String, String> fields = new TreeMap<>();
        parameters.forEach((key, values) -> {
            if (!key.equals("vnp_SecureHash")) fields.put(key, values.getFirst());
        });
        parameters.set("vnp_SecureHash", VnpayGateway.hmac(SECRET, VnpayGateway.canonical(fields)));
        when(ops.updateFirst(any(Query.class), any(Update.class), eq(Order.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));

        assertEquals("00", service.ipn(parameters).rspCode());
        assertEquals(OnlinePaymentState.SUCCEEDED, updatedState());
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(ops).updateFirst(any(Query.class), update.capture(), eq(Order.class));
        assertEquals(PaymentStatus.PAID,
                ((org.bson.Document) update.getValue().getUpdateObject().get("$set")).get("paymentStatus"));
        verify(ops).insert(any(ProviderTransaction.class));
        verifyNoInteractions(orders);
    }

    @Test
    void signedFailureReleasesResourcesThroughIpn() {
        assertEquals("00", service.ipn(callback("24", "02")).rspCode());
        verify(orders).failOnline(ops, order, NOW);
        assertEquals(OnlinePaymentState.FAILED, updatedState());
        verify(ops, never()).insert(any(Object.class));
    }

    @Test
    void uncertainIpnKeepsReservations() {
        assertEquals("00", service.ipn(callback("00", "01")).rspCode());
        verifyNoInteractions(orders);
        assertEquals(OnlinePaymentState.REQUIRES_RECONCILIATION, updatedState());
    }

    @Test
    void invalidSignatureCannotChangePaymentOrOrder() {
        var parameters = callback("24", "02");
        parameters.set("vnp_SecureHash", "0".repeat(128));
        assertEquals("97", service.ipn(parameters).rspCode());
        verifyNoInteractions(ops, orders);
    }

    @Test void paymentExpiredBeyondGraceCancelsAndReleasesOnce() {
        payment.setExpiresAt(NOW.minus(GRACE));
        assertTrue(service.expirePending(PAYMENT_ID));
        verify(orders).failOnline(ops, order, NOW);
        assertEquals(OnlinePaymentState.FAILED, updatedState());
        payment.setState(OnlinePaymentState.FAILED);
        assertFalse(service.expirePending(PAYMENT_ID));
        verify(orders, times(1)).failOnline(ops, order, NOW);
    }

    @Test void unexpiredPaymentKeepsReservations() {
        payment.setExpiresAt(NOW.plusMillis(1));
        assertFalse(service.expirePending(PAYMENT_ID));
        verifyNoInteractions(orders);
        verify(ops, never()).updateFirst(any(Query.class), any(Update.class), eq(Payment.class));
    }

    @Test void expiredLinkWithinGraceStillKeepsReservationsForALateIpn() {
        payment.setExpiresAt(NOW.minus(GRACE).plusMillis(1));
        assertFalse(service.expirePending(PAYMENT_ID));
        verifyNoInteractions(orders);
        verify(ops, never()).updateFirst(any(Query.class), any(Update.class), eq(Payment.class));
    }

    @Test void stalePendingPaymentOfCancelledOrderIsClosedWithoutReleasingAgain() {
        payment.setExpiresAt(NOW.minus(GRACE));
        order.setStatus(OrderStatus.CANCELLED);
        order.setPaymentStatus(PaymentStatus.CANCELLED);
        assertTrue(service.expirePending(PAYMENT_ID));
        assertEquals(OnlinePaymentState.FAILED, updatedState());
        verifyNoInteractions(orders);
    }

    @Test void paidOrReconciliationPaymentsCannotBeExpired() {
        payment.setExpiresAt(NOW.minusSeconds(1));
        for (var state : new OnlinePaymentState[]{OnlinePaymentState.SUCCEEDED, OnlinePaymentState.REFUND_REQUIRED,
                OnlinePaymentState.REQUIRES_RECONCILIATION, OnlinePaymentState.FAILED}) {
            payment.setState(state);
            assertFalse(service.expirePending(PAYMENT_ID));
        }
        verifyNoInteractions(orders);
        verify(ops, never()).updateFirst(any(Query.class), any(Update.class), eq(Payment.class));
    }

    @Test void concurrentlyChangedPaymentCannotReleaseResources() {
        payment.setExpiresAt(NOW.minus(GRACE));
        when(ops.updateFirst(any(Query.class), any(Update.class), eq(Payment.class)))
                .thenReturn(UpdateResult.acknowledged(0, 0L, null));
        assertThrows(backend.exception.ResourceConflictException.class, () -> service.expirePending(PAYMENT_ID));
        verifyNoInteractions(orders);
    }

    @Test void lateSuccessfulIpnAfterExpirationRequiresRefund() {
        payment.setState(OnlinePaymentState.FAILED);
        order.setStatus(OrderStatus.CANCELLED);
        var parameters = callback("00", "00");
        parameters.set("vnp_TransactionNo", "123456");
        parameters.set("vnp_PayDate", "20261021160000");
        Map<String, String> fields = new TreeMap<>();
        parameters.forEach((key, values) -> { if (!key.equals("vnp_SecureHash")) fields.put(key, values.getFirst()); });
        parameters.set("vnp_SecureHash", VnpayGateway.hmac(SECRET, VnpayGateway.canonical(fields)));
        assertEquals("00", service.ipn(parameters).rspCode());
        assertEquals(OnlinePaymentState.REFUND_REQUIRED, updatedState());
        verifyNoInteractions(orders);
        verify(ops, never()).updateFirst(any(Query.class), any(Update.class), eq(Order.class));
    }

    private Object updatedState() {
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(ops).updateFirst(any(Query.class), update.capture(), eq(Payment.class));
        return ((org.bson.Document) update.getValue().getUpdateObject().get("$set")).get("state");
    }

    private LinkedMultiValueMap<String, String> callback(String response, String status) {
        Map<String, String> fields = new TreeMap<>(Map.of("vnp_TmnCode", "TEST1234",
                "vnp_TxnRef", PAYMENT_ID, "vnp_Amount", "10000000",
                "vnp_ResponseCode", response, "vnp_TransactionStatus", status));
        fields.put("vnp_SecureHash", VnpayGateway.hmac(SECRET, VnpayGateway.canonical(fields)));
        var parameters = new LinkedMultiValueMap<String, String>();
        fields.forEach(parameters::add);
        return parameters;
    }
}
