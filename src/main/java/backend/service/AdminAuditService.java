package backend.service;

import backend.dto.audit.AdminAuditSearchRequest;
import backend.dto.common.PageResponse;
import backend.model.*;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class AdminAuditService {
    private final MongoTemplate mongo;
    private final Clock clock;
    private final Validator validator;
    public AdminAuditService(MongoTemplate mongo, Clock clock, Validator validator) {
        this.mongo = mongo; this.clock = clock; this.validator = validator;
    }

    /**
     * MUST receive the same session-bound operations as the business write. Do not catch insert failures.
     * A retry creates a fresh event ID: the previous callback's insert was aborted, not committed.
     * Unknown-commit retry is handled by the driver without rerunning this callback.
     */
    public void append(MongoOperations ops, String actor, AdminAuditAction action, String resourceId,
                       Map<String, String> before, Map<String, String> after, String reason) {
        requireActor(actor);
        ops.insert(new AdminAuditEvent(UUID.randomUUID().toString(), 1, actor, Objects.requireNonNull(action),
                Objects.requireNonNull(resourceId), Map.copyOf(before), Map.copyOf(after), reason,
                clock.instant().truncatedTo(ChronoUnit.MILLIS)));
    }

    public PageResponse<AdminAuditEvent> list(AdminAuditSearchRequest request) {
        if (request == null) throw new IllegalArgumentException("Thiếu query audit");
        var violations = validator.validate(request);
        if (!violations.isEmpty()) throw new ConstraintViolationException(violations);
        Criteria filter = Criteria.where("schemaVersion").is(1);
        if (request.getAction() != null) filter.and("action").is(request.getAction());
        if (request.getActorId() != null) filter.and("actorId").is(request.getActorId());
        if (request.getResourceId() != null) filter.and("resourceId").is(request.getResourceId());
        long total = mongo.count(query(filter), AdminAuditEvent.class);
        var pageable = request.pageable();
        return PageResponse.from(new PageImpl<>(mongo.find(query(filter).with(pageable), AdminAuditEvent.class), pageable, total));
    }

    // Allowlisted snapshots, not entity serialization. Never add password, OTP, tokens, recipient or review text.
    public static Map<String, String> snapshot(Product p) {
        return p == null ? Map.of() : fields("version", p.getVersion(), "status", p.getStatus(), "deleted", p.getDeletedAt() != null,
                "price", p.getPrice(), "stockQuantity", p.getStockQuantity(), "subCategoryId", p.getSubCategoryId());
    }
    public static Map<String, String> snapshot(Coupon c) {
        return c == null ? Map.of() : fields("version", c.getVersion(), "status", c.getStatus(), "discountType", c.getDiscountType(),
                "discountValue", c.getDiscountValue(), "minOrderAmount", c.getMinOrderAmount(), "maxDiscountAmount", c.getMaxDiscountAmount(),
                "startDate", c.getStartDate(), "endDate", c.getEndDate(), "usageLimit", c.getUsageLimit(),
                "usedCount", c.getUsedCount(), "hasBeenUsed", c.isHasBeenUsed());
    }
    public static Map<String, String> snapshot(User u) {
        return fields("role", u.getRole(), "locked", u.isLocked(), "status", u.getStatus(), "tokenVersion", u.getTokenVersion());
    }
    public static Map<String, String> snapshot(Order o) {
        return fields("version", o.getVersion(), "status", o.getStatus(), "paymentStatus", o.getPaymentStatus());
    }
    public static Map<String, String> snapshot(Review r) {
        return fields("version", r.getVersion(), "status", r.getStatus(), "deleted", r.getDeletedAt() != null);
    }
    private static Map<String, String> fields(Object... pairs) {
        Map<String, String> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            if (pairs[i + 1] != null) result.put((String) pairs[i], pairs[i + 1].toString());
        }
        return Map.copyOf(result);
    }
    public static void requireActor(String actor) {
        if (actor == null || !actor.matches("\\S{1,100}")) throw new BadCredentialsException("Không xác định được người thao tác");
    }
    private Query query(Criteria filter) { return Query.query(filter).maxTime(Duration.ofSeconds(3)); }
}
