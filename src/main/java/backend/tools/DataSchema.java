package backend.tools;

import backend.util.AccountText;
import backend.util.CatalogText;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Collation;
import org.bson.Document;
import org.bson.types.Decimal128;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Explicit, non-destructive migration: reports collisions, never picks a winner or deletes data. */
public final class DataSchema {
    private final MongoDatabase database;
    private static final Map<String, String> KEYS = Map.of("users", "emailKey", "categories", "nameKey", "coupons", "codeKey");

    public DataSchema(MongoDatabase database) { this.database = database; }

    public record Audit(List<String> issues, int documents, int updatesRequired) {
        public boolean safe() { return issues.isEmpty(); }
    }
    private record Change(String collection, Document predicate, Document fields) {}
    private record Plan(Audit audit, List<Change> changes) {}

    public Audit audit() { return plan().audit(); }

    public Audit apply() {
        requireAcknowledgedWrites();
        Plan plan = plan();
        if (!plan.audit().safe()) throw new IllegalStateException("Schema audit has collisions/invalid records; no data changed");
        for (Change change : plan.changes()) {
            var result = database.getCollection(change.collection()).updateOne(change.predicate(), new Document("$set", change.fields()));
            if (result.getMatchedCount() != 1) {
                throw new IllegalStateException("Concurrent database change detected; stop writers and rerun audit");
            }
        }
        for (var entry : KEYS.entrySet()) {
            database.getCollection(entry.getKey()).createIndex(new Document(entry.getValue(), 1),
                    new IndexOptions().unique(true).collation(Collation.builder().locale("simple").build()).name(uniqueIndexName(entry.getKey())));
        }
        database.getCollection("auth_sessions").createIndex(new Document("expiresAt", 1),
                new IndexOptions().expireAfter(0L, TimeUnit.SECONDS).name("ttl_auth_sessions_v1"));
        database.getCollection("auth_rate_limits").createIndex(new Document("expiresAt", 1),
                new IndexOptions().expireAfter(0L, TimeUnit.SECONDS).name("ttl_auth_rate_limits_v1"));
        // New COD orders use the built-in unique _id for idempotency. These are listing indexes, not backfills.
        database.getCollection("orders").createIndex(new Document("userId", 1).append("createdAt", -1).append("_id", 1),
                new IndexOptions().name("ix_orders_owner_created_v1"));
        database.getCollection("orders").createIndex(new Document("status", 1).append("createdAt", -1).append("_id", 1),
                new IndexOptions().name("ix_orders_status_created_v1"));
        // Verified reviews use deterministic _id(orderId, productId), including hidden/deleted tombstones.
        // These are listing indexes only; never reinterpret/backfill legacy reviews.
        database.getCollection("reviews").createIndex(new Document("schemaVersion", 1).append("productId", 1)
                        .append("status", 1).append("deletedAt", 1).append("createdAt", -1).append("_id", 1),
                new IndexOptions().name("ix_reviews_public_created_v1"));
        database.getCollection("reviews").createIndex(new Document("schemaVersion", 1).append("userId", 1)
                        .append("createdAt", -1).append("_id", 1), new IndexOptions().name("ix_reviews_owner_created_v1"));
        database.getCollection("reviews").createIndex(new Document("schemaVersion", 1).append("createdAt", -1).append("_id", 1),
                new IndexOptions().name("ix_reviews_admin_created_v1"));
        // E2 append-only audit: no TTL, backfill or new startup gate. Install deliberately with SchemaTool apply.
        database.getCollection("payments").createIndex(new Document("schemaVersion", 1).append("state", 1)
                        .append("expiresAt", 1), new IndexOptions().name("ix_payments_reconciliation_v1"));
        // No TTL: unresolved/paid payment records and provider transaction bindings must not disappear.
        database.getCollection("admin_audit_events").createIndex(new Document("schemaVersion", 1)
                        .append("occurredAt", -1).append("_id", 1), new IndexOptions().name("ix_admin_audit_created_v1"));
        database.getCollection("admin_audit_events").createIndex(new Document("schemaVersion", 1).append("resourceId", 1)
                        .append("occurredAt", -1).append("_id", 1), new IndexOptions().name("ix_admin_audit_resource_v1"));
        database.getCollection("admin_audit_events").createIndex(new Document("schemaVersion", 1).append("actorId", 1)
                        .append("occurredAt", -1).append("_id", 1), new IndexOptions().name("ix_admin_audit_actor_v1"));
        // E3 read-only metrics: explicit performance indexes, not migrations or startup requirements.
        database.getCollection("orders").createIndex(new Document("schemaVersion", 1).append("paymentMethod", 1)
                        .append("currency", 1).append("createdAt", 1), new IndexOptions().name("ix_orders_dashboard_created_v1"));
        database.getCollection("orders").createIndex(new Document("schemaVersion", 1).append("paymentMethod", 1)
                        .append("currency", 1).append("status", 1).append("paymentStatus", 1)
                        .append("history.status", 1).append("history.at", 1), new IndexOptions().name("ix_orders_dashboard_completed_v1"));
        requireReady();
        return plan.audit();
    }

    public void requireReady() {
        requireAcknowledgedWrites();
        for (var entry : KEYS.entrySet()) {
            boolean valid = false;
            for (Document index : database.getCollection(entry.getKey()).listIndexes()) {
                if (uniqueIndexName(entry.getKey()).equals(index.getString("name"))
                        && Boolean.TRUE.equals(index.getBoolean("unique"))
                        && new Document(entry.getValue(), 1).equals(index.get("key"))
                        && !Boolean.TRUE.equals(index.getBoolean("sparse")) && index.get("partialFilterExpression") == null
                        && (index.get("collation") == null || "simple".equals(index.get("collation", Document.class).getString("locale")))) valid = true;
            }
            if (!valid) throw new IllegalStateException("Required unique index missing: " + entry.getKey() + ". Run SchemaTool audit/apply while API is stopped");
        }
        for (String collection : List.of("auth_sessions", "auth_rate_limits")) {
            boolean ttlReady = false;
            for (Document index : database.getCollection(collection).listIndexes()) {
                if (new Document("expiresAt", 1).equals(index.get("key")) && index.get("expireAfterSeconds") instanceof Number seconds
                        && seconds.longValue() == 0) ttlReady = true;
            }
            if (!ttlReady) throw new IllegalStateException("Required TTL index missing: " + collection);
        }
        Audit audit = audit();
        if (!audit.safe() || audit.updatesRequired() != 0) {
            throw new IllegalStateException("Canonical keys, versions, product prices or coupon rules are not ready. Run SchemaTool audit before starting the API");
        }
    }

    private void requireAcknowledgedWrites() {
        if (!database.getWriteConcern().isAcknowledged()) {
            throw new IllegalStateException("Acknowledged MongoDB writes are required for optimistic locking; w=0 is unsupported");
        }
    }

    private Plan plan() {
        List<String> issues = new ArrayList<>();
        List<Change> changes = new ArrayList<>();
        int count = 0;
        for (String collection : List.of("users", "categories", "coupons", "products")) {
            Map<String, Object> seen = new HashMap<>();
            for (Document document : database.getCollection(collection).find()) {
                count++;
                Object id = document.get("_id");
                Document fields = new Document();
                Document predicate = new Document("_id", id);
                if (collection.equals("products")) {
                    try {
                        Object originalPrice = document.get("price");
                        BigDecimal value;
                        if (originalPrice instanceof Decimal128 decimal) value = decimal.bigDecimalValue();
                        else if (originalPrice instanceof String text) value = new BigDecimal(text.trim());
                        else if (originalPrice instanceof Number number) value = new BigDecimal(number.toString());
                        else throw new IllegalArgumentException();
                        if (value.signum() <= 0) throw new IllegalArgumentException();
                        // Decimal128 constructor refuses unrepresentable values rather than rounding money.
                        Decimal128 price = new Decimal128(value);
                        setIfDifferent(document, fields, "price", price);
                        predicate.put("price", originalPrice);
                    } catch (RuntimeException e) {
                        issues.add("Invalid product price products: " + id);
                        continue;
                    }
                }
                if (collection.equals("coupons")) {
                    try {
                        planCoupon(document, fields, predicate);
                    } catch (RuntimeException e) {
                        issues.add("Invalid coupon policy coupons: " + id);
                        continue;
                    }
                }
                try {
                    if (KEYS.containsKey(collection)) {
                        String source = switch (collection) { case "users" -> "email"; case "categories" -> "name"; default -> "code"; };
                        String original = document.getString(source);
                        String normalized = switch (collection) {
                            case "users" -> AccountText.emailKey(original);
                            case "categories" -> CatalogText.categoryName(original);
                            default -> CatalogText.couponCode(original);
                        };
                        String key = collection.equals("categories") ? CatalogText.categoryKey(normalized) : normalized;
                        if (collection.equals("users") && !key.matches("[^\\s@]+@[^\\s@]+")) throw new IllegalArgumentException();
                        Object previous = seen.putIfAbsent(key, id);
                        if (previous != null) issues.add("Collision " + collection + ": " + previous + ", " + id);
                        setIfDifferent(document, fields, source, normalized);
                        setIfDifferent(document, fields, KEYS.get(collection), key);
                        predicate.put(source, original);
                        predicate.put(KEYS.get(collection), document.get(KEYS.get(collection)));
                    }
                    String versionField = collection.equals("users") ? "tokenVersion" : "version";
                    Object version = document.get(versionField);
                    if (version == null && !document.containsKey(versionField)) {
                        fields.put(versionField, 0L);
                        predicate.put(versionField, new Document("$exists", false));
                    } else if (!(version instanceof Integer || version instanceof Long) || ((Number) version).longValue() < 0) {
                        issues.add("Invalid version " + collection + ": " + id);
                    }
                    if (!fields.isEmpty()) changes.add(new Change(collection, predicate, fields));
                } catch (RuntimeException e) {
                    issues.add("Invalid canonical value " + collection + ": " + id);
                }
            }
        }
        return new Plan(new Audit(List.copyOf(issues), count, changes.size()), changes);
    }

    private void setIfDifferent(Document document, Document fields, String field, Object value) {
        if (!Objects.equals(document.get(field), value)) fields.put(field, value);
    }

    private void planCoupon(Document document, Document fields, Document predicate) {
        String type = normalizedEnum(document.getString("discountType"), "FIXED", "PERCENT");
        String status = normalizedEnum(document.getString("status"), "ACTIVE", "INACTIVE");
        setWithPredicate(document, fields, predicate, "discountType", type);
        setWithPredicate(document, fields, predicate, "status", status);

        Decimal128 discountValue = requiredPositiveDecimal(document, "discountValue");
        Decimal128 minimum = optionalNonNegativeDecimal(document, "minOrderAmount", new Decimal128(BigDecimal.ZERO));
        Decimal128 maximum = optionalPositiveDecimal(document, "maxDiscountAmount");
        if (type.equals("PERCENT")) {
            if (discountValue.bigDecimalValue().compareTo(BigDecimal.valueOf(100)) > 0 || maximum == null) {
                throw new IllegalArgumentException();
            }
        }
        setWithPredicate(document, fields, predicate, "discountValue", discountValue);
        setWithPredicate(document, fields, predicate, "minOrderAmount", minimum);
        if (maximum != null) setWithPredicate(document, fields, predicate, "maxDiscountAmount", maximum);

        int usageLimit = requiredNonNegativeInt(document.get("usageLimit"));
        int usedCount = document.containsKey("usedCount") && document.get("usedCount") != null
                ? requiredNonNegativeInt(document.get("usedCount")) : 0;
        if (usageLimit > 0 && usedCount > usageLimit) throw new IllegalArgumentException();
        if (!document.containsKey("usedCount") || document.get("usedCount") == null) {
            setWithPredicate(document, fields, predicate, "usedCount", usedCount);
        }

        Instant start = instant(document.get("startDate"));
        Instant end = instant(document.get("endDate"));
        if (!start.isBefore(end)) throw new IllegalArgumentException();
    }

    private String normalizedEnum(String value, String... allowed) {
        if (value == null) throw new IllegalArgumentException();
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (Arrays.stream(allowed).noneMatch(normalized::equals)) throw new IllegalArgumentException();
        return normalized;
    }

    private Decimal128 requiredPositiveDecimal(Document document, String field) {
        Decimal128 value = decimal(document.get(field));
        if (value.bigDecimalValue().signum() <= 0) throw new IllegalArgumentException();
        return value;
    }

    private Decimal128 optionalNonNegativeDecimal(Document document, String field, Decimal128 defaultValue) {
        if (!document.containsKey(field) || document.get(field) == null) return defaultValue;
        Decimal128 value = decimal(document.get(field));
        if (value.bigDecimalValue().signum() < 0) throw new IllegalArgumentException();
        return value;
    }

    private Decimal128 optionalPositiveDecimal(Document document, String field) {
        if (!document.containsKey(field) || document.get(field) == null) return null;
        return requiredPositiveDecimal(document, field);
    }

    private Decimal128 decimal(Object original) {
        BigDecimal value;
        if (original instanceof Decimal128 decimal) value = decimal.bigDecimalValue();
        else if (original instanceof String text) value = new BigDecimal(text.trim());
        else if (original instanceof Number number) value = new BigDecimal(number.toString());
        else throw new IllegalArgumentException();
        return new Decimal128(value);
    }

    private int requiredNonNegativeInt(Object value) {
        if (!(value instanceof Integer || value instanceof Long)) throw new IllegalArgumentException();
        long number = ((Number) value).longValue();
        if (number < 0 || number > Integer.MAX_VALUE) throw new IllegalArgumentException();
        return (int) number;
    }

    private Instant instant(Object value) {
        if (value instanceof Date date) return date.toInstant();
        if (value instanceof LocalDateTime local) return local.toInstant(ZoneOffset.UTC);
        if (value instanceof Instant instant) return instant;
        throw new IllegalArgumentException();
    }

    private void setWithPredicate(Document document, Document fields, Document predicate, String field, Object value) {
        Object original = document.get(field);
        if (!Objects.equals(original, value)) {
            fields.put(field, value);
            predicate.put(field, document.containsKey(field) ? original : new Document("$exists", false));
        }
    }

    private String uniqueIndexName(String collection) { return "uq_" + collection + "_" + KEYS.get(collection) + "_v1"; }
}
