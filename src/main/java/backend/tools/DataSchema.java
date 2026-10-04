package backend.tools;

import backend.util.AccountText;
import backend.util.CatalogText;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Collation;
import org.bson.Document;
import org.bson.types.Decimal128;
import java.math.BigDecimal;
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
        requireReady();
        return plan.audit();
    }

    public void requireReady() {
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
            throw new IllegalStateException("Canonical keys/versions/product prices are not ready. Run SchemaTool audit before starting the API");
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

    private String uniqueIndexName(String collection) { return "uq_" + collection + "_" + KEYS.get(collection) + "_v1"; }
}
