package backend.service;

import backend.model.OnlinePaymentState;
import backend.model.Payment;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.Clock;
import java.time.Duration;

@Component
@Slf4j
public class PaymentExpirationJob {
    private final MongoTemplate mongo;
    private final PaymentService payments;
    private final Clock clock;

    public PaymentExpirationJob(MongoTemplate mongo, PaymentService payments, Clock clock) {
        this.mongo = mongo; this.payments = payments; this.clock = clock;
    }

    @Scheduled(fixedDelay = 30000, initialDelay = 30000)
    public void expire() {
        try {
            Query query = Query.query(Criteria.where("schemaVersion").is(1)
                    .and("state").is(OnlinePaymentState.PENDING).and("expiresAt").lte(clock.instant()))
                    .with(Sort.by("expiresAt").ascending()).limit(25).maxTime(Duration.ofSeconds(3));
            query.fields().include("id");
            for (Payment payment : mongo.find(query, Payment.class)) {
                try {
                    if (payments.expirePending(payment.getId())) log.info("Cancelled expired VNPay payment {}", payment.getId());
                } catch (RuntimeException error) {
                    log.warn("Unable to expire VNPay payment {} ({})", payment.getId(), error.getClass().getSimpleName());
                }
            }
        } catch (RuntimeException error) {
            log.warn("Unable to scan expired VNPay payments ({})", error.getClass().getSimpleName());
        }
    }
}
