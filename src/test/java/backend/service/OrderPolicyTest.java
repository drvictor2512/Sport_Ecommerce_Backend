package backend.service;

import backend.dto.order.CheckoutRequest;
import backend.model.ShippingRecipient;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.math.BigDecimal;
import java.time.Clock;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderPolicyTest {
    @ParameterizedTest
    @ValueSource(strings = {"-1", "0.1", "1000000000000000"})
    void invalidShippingConfigurationIsRejected(String fee) {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThatThrownBy(() -> new OrderService(mock(MongoTemplate.class), mock(OrderTransactions.class), mock(CouponService.class),
                    Clock.systemUTC(), factory.getValidator(), new BigDecimal(fee), mock(backend.configure.VnpayProperties.class))).isInstanceOf(IllegalArgumentException.class);
        }
    }
    @ParameterizedTest
    @ValueSource(strings = {"", "has space", "a/b", "mã"})
    void invalidKeyStopsBeforeTransaction(String key) {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var transactions = mock(OrderTransactions.class);
            var service = new OrderService(mock(MongoTemplate.class), transactions, mock(CouponService.class), Clock.systemUTC(),
                    factory.getValidator(), new BigDecimal("30000"), mock(backend.configure.VnpayProperties.class));
            assertThatThrownBy(() -> service.checkout("owner", key, new CheckoutRequest(0L,
                    new ShippingRecipient("Name", "0901234567", "Address"), null))).isInstanceOf(IllegalArgumentException.class);
            verifyNoInteractions(transactions);
        }
    }
    @Test
    void serviceEnforcesNestedValidationWithoutController() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var transactions = mock(OrderTransactions.class);
            var service = new OrderService(mock(MongoTemplate.class), transactions, mock(CouponService.class), Clock.systemUTC(),
                    factory.getValidator(), BigDecimal.ZERO, mock(backend.configure.VnpayProperties.class));
            assertThatThrownBy(() -> service.checkout("owner", "key", new CheckoutRequest(-1L,
                    new ShippingRecipient(" ", "bad", ""), null))).isInstanceOf(jakarta.validation.ConstraintViolationException.class);
            verifyNoInteractions(transactions);
        }
    }
}
