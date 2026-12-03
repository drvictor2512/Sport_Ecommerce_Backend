package backend.service;

import backend.model.*;
import com.mongodb.client.result.UpdateResult;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PaymentExpirationJobTest {
    @Test void scansOnlyPaymentsExpiredBeyondGraceAndContinuesAfterAnItemFails() {
        var mongo = mock(MongoTemplate.class);
        var payments = mock(PaymentService.class);
        Instant now = Instant.parse("2026-11-13T10:00:00Z");
        when(mongo.find(any(Query.class), eq(Payment.class))).thenReturn(List.of(
                Payment.builder().id("first").build(), Payment.builder().id("second").build()));
        when(payments.expirePending("first")).thenThrow(new IllegalStateException());
        var config = new backend.configure.VnpayProperties("", "", "", "", 15, 7);
        new PaymentExpirationJob(mongo, payments, Clock.fixed(now, ZoneOffset.UTC), config).expire();
        verify(payments).expirePending("second");
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(Payment.class));
        assertEquals(25, query.getValue().getLimit());
        assertEquals(OnlinePaymentState.PENDING, query.getValue().getQueryObject().get("state"));
        assertEquals(now.minus(Duration.ofMinutes(7)),
                query.getValue().getQueryObject().get("expiresAt", org.bson.Document.class).get("$lte"));
    }

    @Test void invalidGraceIsRejectedAtStartup() {
        assertThrows(IllegalArgumentException.class, () -> new backend.configure.VnpayProperties("", "", "", "", 15, -1));
        assertThrows(IllegalArgumentException.class, () -> new backend.configure.VnpayProperties("", "", "", "", 15, 61));
    }

    @Test void cancellationRestoresStockAndCouponWithoutTouchingCart() {
        var mongo = mock(MongoTemplate.class);
        when(mongo.updateFirst(any(Query.class), any(Update.class), any(Class.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));
        var service = new OrderService(mongo, mock(OrderTransactions.class), mock(CouponService.class), Clock.systemUTC(),
                mock(Validator.class), BigDecimal.ZERO, mock(backend.configure.VnpayProperties.class));
        Order order = Order.builder().id("order").version(0L).paymentMethod("VNPAY").status(OrderStatus.PENDING)
                .paymentStatus(PaymentStatus.UNPAID)
                .items(List.of(new OrderDetail("product", "Ball", null, 2, BigDecimal.TEN, new BigDecimal("20"))))
                .coupon(new OrderCouponSnapshot("coupon", "SALE", CouponDiscountType.FIXED, BigDecimal.ONE,
                        BigDecimal.ZERO, null, null, null)).build();
        service.failOnline(mongo, order, Instant.now());
        var stock = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), stock.capture(), eq(Product.class));
        assertEquals(2, stock.getValue().getUpdateObject().get("$inc", org.bson.Document.class).get("stockQuantity"));
        var coupon = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), coupon.capture(), eq(Coupon.class));
        assertEquals(-1, coupon.getValue().getUpdateObject().get("$inc", org.bson.Document.class).get("usedCount"));
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(Cart.class));
    }
}
