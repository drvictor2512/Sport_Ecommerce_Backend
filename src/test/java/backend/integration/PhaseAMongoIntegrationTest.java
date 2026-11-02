package backend.integration;

import backend.App;
import backend.configure.MongoAuditingConfig;
import backend.model.*;
import backend.repository.*;
import backend.service.*;
import backend.tools.DataSchema;
import com.mongodb.client.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import tools.jackson.databind.json.JsonMapper;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntFunction;
import static org.assertj.core.api.Assertions.*;

/** Only an explicitly supplied loopback server is used; .env / production Mongo are never read. */
@EnabledIfSystemProperty(named = "mongo.it.uri", matches = "mongodb://127\\.0\\.0\\.1:\\d+")
class PhaseAMongoIntegrationTest {
    private MongoClient client;
    private MongoDatabase database;
    private MongoTemplate mongo;
    private String databaseName;

    @BeforeEach void setup() {
        databaseName = "sport_phase_a_it_" + UUID.randomUUID().toString().replace("-", "");
        client = MongoClients.create(System.getProperty("mongo.it.uri"));
        database = client.getDatabase(databaseName);
        mongo = new MongoTemplate(client, databaseName);
        var converter = (MappingMongoConverter) mongo.getConverter();
        converter.setCustomConversions(new MongoAuditingConfig().utcMongoConversions());
        converter.afterPropertiesSet();
    }

    @AfterEach void cleanup() {
        if (client != null) {
            if (databaseName == null || !databaseName.matches("sport_phase_a_it_[0-9a-f]{32}")) throw new IllegalStateException("Unsafe test database name");
            client.getDatabase(databaseName).drop();
            client.close();
        }
    }

    @Test void auditIsReadOnlyAndCollisionsBlockApplyWithoutDeletingRecords() {
        database.getCollection("users").insertMany(List.of(new Document("_id", "one").append("email", "Student@Example.com"),
                new Document("_id", "two").append("email", " student@example.com ")));
        DataSchema schema = new DataSchema(database);
        assertThat(schema.audit().safe()).isFalse();
        assertThatThrownBy(schema::apply).isInstanceOf(IllegalStateException.class);
        assertThat(database.getCollection("users").countDocuments()).isEqualTo(2);
        assertThat(database.getCollection("users").find(new Document("_id", "one")).first()).doesNotContainKey("emailKey");
    }

    @Test void migrationIsIdempotentPreservesPasswordAndCreatesUniqueAndTtlIndexes() {
        database.getCollection("users").insertOne(new Document("_id", "user").append("email", " Student@Example.com ").append("password", "unchanged-hash"));
        database.getCollection("categories").insertOne(new Document("_id", "category").append("name", " Sports "));
        database.getCollection("coupons").insertOne(validLegacyCoupon("coupon", " sale10 "));
        DataSchema schema = new DataSchema(database); schema.apply(); schema.apply(); schema.requireReady();
        Document user = database.getCollection("users").find().first();
        assertThat(user).containsEntry("emailKey", "student@example.com").containsEntry("password", "unchanged-hash");
        Document coupon = database.getCollection("coupons").find().first();
        assertThat(coupon).containsEntry("code", "SALE10").containsEntry("discountType", "FIXED")
                .containsEntry("status", "ACTIVE").containsEntry("usedCount", 0);
        assertThat(coupon.get("discountValue")).isInstanceOf(org.bson.types.Decimal128.class);
        assertThat(coupon.get("minOrderAmount")).isEqualTo(new org.bson.types.Decimal128(java.math.BigDecimal.ZERO));
        assertThat(database.getCollection("auth_sessions").listIndexes().into(new ArrayList<>())).anyMatch(i -> i.containsKey("expireAfterSeconds"));
    }

    @Test void invalidCouponPolicyBlocksMigrationWithoutChangingDocument() {
        Document invalid = validLegacyCoupon("invalid", "PERCENT10")
                .append("discountType", "PERCENT").append("discountValue", 101).append("maxDiscountAmount", null);
        database.getCollection("coupons").insertOne(invalid);

        DataSchema schema = new DataSchema(database);
        assertThat(schema.audit().issues()).contains("Invalid coupon policy coupons: invalid");
        assertThatThrownBy(schema::apply).isInstanceOf(IllegalStateException.class);
        assertThat(database.getCollection("coupons").find(new Document("_id", "invalid")).first())
                .containsEntry("code", "PERCENT10").containsEntry("discountValue", 101);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"missingType", "invalidStatus", "negativeValue",
            "negativeMinimum", "negativeCap", "negativeUsage", "negativeUsed", "usageOverflow", "equalDates"})
    void couponPolicyAuditRejectsInvalidDocumentsBeforeAnyMigrationWrite(String field) {
        Document invalid = validLegacyCoupon("invalid", " bad10 ");
        switch (field) {
            case "missingType" -> invalid.remove("discountType");
            case "invalidStatus" -> invalid.put("status", "UNKNOWN");
            case "negativeValue" -> invalid.put("discountValue", -1);
            case "negativeMinimum" -> invalid.put("minOrderAmount", -1);
            case "negativeCap" -> invalid.put("maxDiscountAmount", -1);
            case "negativeUsage" -> invalid.put("usageLimit", -1);
            case "negativeUsed" -> invalid.put("usedCount", -1);
            case "usageOverflow" -> { invalid.put("usageLimit", 1); invalid.put("usedCount", 2); }
            case "equalDates" -> invalid.put("endDate", invalid.get("startDate"));
            default -> throw new AssertionError(field);
        }
        database.getCollection("coupons").insertMany(List.of(validLegacyCoupon("valid", " good10 "), invalid));
        Document before = database.getCollection("coupons").find(new Document("_id", "invalid")).first();

        DataSchema schema = new DataSchema(database);
        assertThat(schema.audit().issues()).contains("Invalid coupon policy coupons: invalid");
        assertThatThrownBy(schema::apply).isInstanceOf(IllegalStateException.class);
        assertThat(database.getCollection("coupons").find(new Document("_id", "invalid")).first()).isEqualTo(before);
        assertThat(database.getCollection("coupons").find(new Document("_id", "valid")).first())
                .containsEntry("code", " good10 ").doesNotContainKey("codeKey");
    }

    @Test void requiredIndexGateRefusesLegacyDatabase() {
        database.getCollection("users").insertOne(new Document("email", "student@example.com"));
        assertThatThrownBy(() -> new DataSchema(database).requireReady()).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @CsvSource({"users,email,emailKey,student@example.com", "categories,name,nameKey,sports", "coupons,code,codeKey,SALE10"})
    void uniqueCanonicalIndexesAllowOnlyOneConcurrentInsert(String collection, String source, String keyField, String key) throws Exception {
        new DataSchema(database).apply();
        List<Boolean> results = parallel(12, i -> {
            try {
                database.getCollection(collection).insertOne(new Document("_id", "record-" + i).append(source, key)
                        .append(keyField, key).append(collection.equals("users") ? "tokenVersion" : "version", 0L));
                return true;
            } catch (com.mongodb.MongoWriteException e) { assertThat(e.getError().getCode()).isEqualTo(11000); return false; }
        });
        assertThat(results.stream().filter(Boolean::booleanValue).count()).isEqualTo(1);
    }

    @Test void nfcCategoryCollisionIsReportedBeforeMigration() {
        database.getCollection("categories").insertMany(List.of(new Document("_id", "one").append("name", "Café"),
                new Document("_id", "two").append("name", "Cafe\u0301")));
        assertThat(new DataSchema(database).audit().safe()).isFalse();
    }

    @Test void concurrentOtpConsumptionChangesPasswordAndVersionExactlyOnce() throws Exception {
        User user = otpUser(); mongo.insert(user);
        var repository = new UserStateRepositoryImpl(mongo);
        var results = parallel(12, i -> repository.consumeOtp(user, OtpPurpose.RESET_PASSWORD, "new-password-hash", utcNow()));
        assertThat(results.stream().filter(Objects::nonNull).count()).isEqualTo(1);
        User current = mongo.findById(user.getId(), User.class);
        assertThat(current.getPassword()).isEqualTo("new-password-hash");
        assertThat(current.getTokenVersion()).isEqualTo(1); assertThat(current.getOtp()).isNull();
        assertThat(current.getOtpSendCount()).isEqualTo(3);
    }

    @Test void otpAttemptBudgetCannotBeExceededByConcurrentRequests() throws Exception {
        User user = otpUser(); mongo.insert(user);
        var repository = new UserStateRepositoryImpl(mongo);
        var results = parallel(20, i -> repository.reserveOtpAttempt(user, OtpPurpose.RESET_PASSWORD, utcNow(), 5));
        assertThat(results.stream().filter(Objects::nonNull).count()).isEqualTo(5);
        assertThat(mongo.findById(user.getId(), User.class).getOtpVerificationAttempts()).isEqualTo(5);
    }

    @Test void concurrentRefreshRotationHasOnlyOneWinner() throws Exception {
        mongo.insert(AuthSession.builder().id("session").userId("user").refreshIdHash("old-hash").expiresAt(Instant.now().plusSeconds(300)).build());
        var repository = new AuthSessionStateRepositoryImpl(mongo);
        var results = parallel(12, i -> repository.rotate("session", "user", 0L, "old-hash", "new-" + i, Instant.now()));
        assertThat(results.stream().filter(Objects::nonNull).count()).isEqualTo(1);
    }

    @Test void distributedIpRateLimitCannotBeExceededByConcurrentRequests() throws Exception {
        var limiter = new AuthRateLimitService(mongo, 5, 100);
        var results = parallel(20, i -> {
            try { limiter.check("127.0.0.1"); return true; }
            catch (backend.exception.OtpRateLimitException e) { return false; }
        });
        assertThat(results.stream().filter(Boolean::booleanValue).count()).isEqualTo(5);
    }

    @Test void productionSpringWiringSupportsRotationLogoutAndRejectsOldTokensOverHttp() throws Exception {
        new DataSchema(database).apply();
        User user = User.builder().id("http-user").email("student@example.com").emailKey("student@example.com")
                .password(new BCryptPasswordEncoder(4).encode("password123")).role(UserEnum.USER).status(UserStatus.ACTIVE).build();
        mongo.insert(user);
        mongo.insert(User.builder().id("admin-user").email("admin@example.com").emailKey("admin@example.com")
                .password(new BCryptPasswordEncoder(4).encode("password123")).role(UserEnum.ADMIN).status(UserStatus.ACTIVE).build());
        try (var context = new SpringApplicationBuilder(App.class).run(
                "--server.port=0", "--spring.mongodb.uri=" + System.getProperty("mongo.it.uri") + "/" + databaseName,
                "--app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256", "--app.jwt.expiration-ms=60000",
                "--app.jwt.refresh-expiration-ms=3600000", "--server.servlet.session.cookie.name=TEST_SESSION",
                "--app.cloudinary.cloud-name=test-cloud", "--app.cloudinary.api-key=test-key", "--app.cloudinary.api-secret=test-secret",
                "--app.resend.api-key=test-key", "--app.resend.from-email=test@example.com",
                "--app.auth.rate-limit.per-ip-per-minute=1000", "--app.auth.rate-limit.global-per-minute=10000",
                "--logging.level.root=WARN", "--spring.main.banner-mode=off")) {
            int port = ((WebServerApplicationContext) context).getWebServer().getPort();
            var login = request(port, "POST", "/api/auth/login", "{\"email\":\"Student@Example.com\",\"password\":\"password123\"}", null);
            assertThat(login.statusCode()).isEqualTo(200);
            Map<?, ?> data = (Map<?, ?>) JsonMapper.builder().build().readValue(login.body(), Map.class).get("data");
            String access = (String) data.get("token"), refresh = (String) data.get("refreshToken");
            assertThat(request(port, "GET", "/api/users/me", null, access).statusCode()).isEqualTo(200);
            var rotated = request(port, "POST", "/api/auth/refresh", "{\"refreshToken\":\"" + refresh + "\"}", null);
            assertThat(rotated.statusCode()).isEqualTo(200);
            Map<?, ?> rotatedData = (Map<?, ?>) JsonMapper.builder().build().readValue(rotated.body(), Map.class).get("data");
            String rotatedRefresh = (String) rotatedData.get("refreshToken");
            assertThat(request(port, "POST", "/api/auth/refresh", "{\"refreshToken\":\"" + refresh + "\"}", null).statusCode()).isEqualTo(401);
            assertThat(request(port, "POST", "/api/auth/refresh", "{\"refreshToken\":\"" + rotatedRefresh + "\"}", null).statusCode()).isEqualTo(401);
            assertThat(request(port, "POST", "/api/auth/logout", "{}", access).statusCode()).isEqualTo(200);
            assertThat(request(port, "GET", "/api/users/me", null, access).statusCode()).isEqualTo(401);
            assertThat(request(port, "POST", "/api/auth/refresh", "{\"refreshToken\":\"" + refresh + "\"}", null).statusCode()).isEqualTo(401);
            // Password change revokes both old token types through the real custom repository.
            Map<?, ?> fresh = login(port, "student@example.com", "password123");
            String freshAccess = (String) fresh.get("token"), freshRefresh = (String) fresh.get("refreshToken");
            assertThat(request(port, "PUT", "/api/users/password", "{\"oldPassword\":\"password123\",\"newPassword\":\"password456\",\"confirmPassword\":\"password456\"}", freshAccess).statusCode()).isEqualTo(200);
            assertThat(request(port, "GET", "/api/users/me", null, freshAccess).statusCode()).isEqualTo(401);
            assertThat(request(port, "POST", "/api/auth/refresh", "{\"refreshToken\":\"" + freshRefresh + "\"}", null).statusCode()).isEqualTo(401);
            Map<?, ?> unlocked = login(port, "student@example.com", "password456");
            String unlockedToken = (String) unlocked.get("token");
            String adminToken = (String) login(port, "admin@example.com", "password123").get("token");
            String accessPath = "/api/admin/users/http-user/access";
            String lockBody = "{\"role\":\"USER\",\"locked\":true}";
            assertThat(request(port, "PUT", accessPath, lockBody, unlockedToken).statusCode()).isEqualTo(403);
            assertThat(request(port, "PUT", accessPath, lockBody, adminToken).statusCode()).isEqualTo(200);
            assertThat(request(port, "GET", "/api/users/me", null, unlockedToken).statusCode()).isEqualTo(401);
            assertThat(request(port, "PUT", accessPath, "{\"role\":\"USER\",\"locked\":false}", adminToken).statusCode()).isEqualTo(200);
            assertThat(request(port, "GET", "/api/users/me", null, unlockedToken).statusCode()).isEqualTo(401);
            login(port, "student@example.com", "password456");
            // A direct role change is also reflected by the next request; JWT ADMIN is not trusted.
            database.getCollection("users").updateOne(new Document("_id", "admin-user"), new Document("$set", new Document("role", "USER")));
            assertThat(request(port, "PUT", accessPath, lockBody, adminToken).statusCode()).isEqualTo(403);
            // Verify auditing and optimistic locking on actual Spring repositories, not mocked save().
            var coupons = context.getBean(CouponRepository.class);
            Coupon coupon = coupons.save(Coupon.builder().code("audit10")
                    .discountType(CouponDiscountType.FIXED).discountValue(java.math.BigDecimal.TEN)
                    .minOrderAmount(java.math.BigDecimal.ZERO).startDate(utcNow().minusDays(1))
                    .endDate(utcNow().plusDays(1)).usageLimit(0).usedCount(0)
                    .status(CouponStatus.ACTIVE).build());
            assertThat(coupon.getCreatedAt()).isNotNull(); assertThat(coupon.getUpdatedAt()).isNotNull();
            assertThat(coupon.getCodeKey()).isEqualTo("AUDIT10"); assertThat(coupon.getVersion()).isNotNull();
            String previewToken = (String) login(port, "student@example.com", "password456").get("token");
            int usageBefore = coupons.findById(coupon.getId()).orElseThrow().getUsedCount();
            var preview = request(port, "POST", "/api/coupons/preview",
                    "{\"code\":\"audit10\",\"orderAmount\":100}", previewToken);
            assertThat(preview.statusCode()).isEqualTo(200);
            assertThat(preview.body()).contains("\"discountAmount\":10.0000", "\"payableAmount\":90.0000");
            assertThat(coupons.findById(coupon.getId()).orElseThrow().getUsedCount()).isEqualTo(usageBefore);
            // A valid legacy cap may have more than four decimals. HTTP must preserve its upper bound.
            database.getCollection("coupons").updateOne(new Document("codeKey", "AUDIT10"),
                    new Document("$set", new Document("maxDiscountAmount",
                            new org.bson.types.Decimal128(new java.math.BigDecimal("3.33335")))));
            var cappedPreview = request(port, "POST", "/api/coupons/preview",
                    "{\"code\":\"audit10\",\"orderAmount\":100}", previewToken);
            assertThat(cappedPreview.statusCode()).isEqualTo(200);
            assertThat(cappedPreview.body()).contains("\"discountAmount\":3.3333", "\"payableAmount\":96.6667");
            // Simulate a malformed policy written after the startup gate, without restarting the API.
            database.getCollection("coupons").updateOne(new Document("codeKey", "AUDIT10"),
                    new Document("$unset", new Document("discountValue", "")));
            assertThat(request(port, "POST", "/api/coupons/preview",
                    "{\"code\":\"audit10\",\"orderAmount\":100}", previewToken).statusCode()).isEqualTo(422);
            assertThat(coupons.findById(coupon.getId()).orElseThrow().getUsedCount()).isEqualTo(usageBefore);
            database.getCollection("coupons").updateOne(new Document("codeKey", "AUDIT10"),
                    new Document("$set", new Document("discountValue", new org.bson.types.Decimal128(java.math.BigDecimal.TEN))));
            Date created = (Date) database.getCollection("coupons").find().first().get("createdAt");
            assertThat(Duration.between(created.toInstant(), Instant.now()).abs()).isLessThan(Duration.ofSeconds(10));
            Coupon stale = coupons.findById(coupon.getId()).orElseThrow();
            coupon.setStatus(CouponStatus.ACTIVE); coupons.save(coupon);
            assertThatThrownBy(() -> coupons.save(stale)).isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
            assertThat(database.getCollection("auth_rate_limits").countDocuments()).isGreaterThanOrEqualTo(2);
            database.getCollection("auth_rate_limits").updateMany(new Document("_id", new Document("$regex", "^ip:")),
                    new Document("$set", new Document("count", 1000L)));
            var throttled = request(port, "POST", "/api/auth/login", "{\"email\":\"student@example.com\",\"password\":\"password456\"}", null);
            assertThat(throttled.statusCode()).isEqualTo(429);
            assertThat(throttled.headers().firstValue("Retry-After")).isPresent();
        }
    }

    private Map<?, ?> login(int port, String email, String password) throws Exception {
        var response = request(port, "POST", "/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}", null);
        assertThat(response.statusCode()).isEqualTo(200);
        return (Map<?, ?>) JsonMapper.builder().build().readValue(response.body(), Map.class).get("data");
    }

    private HttpResponse<String> request(int port, String method, String path, String body, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(10));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (body != null) builder.header("Content-Type", "application/json");
        builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private User otpUser() { return User.builder().id("otp-user").email("otp@example.com").password("old-hash")
            .role(UserEnum.USER).status(UserStatus.ACTIVE).otp("otp-hash").otpPurpose(OtpPurpose.RESET_PASSWORD)
            .otpExpiredAt(utcNow().plusMinutes(5)).otpSendCount(3).build(); }
    private LocalDateTime utcNow() { return LocalDateTime.now(ZoneOffset.UTC); }
    private Document validLegacyCoupon(String id, String code) {
        return new Document("_id", id).append("code", code).append("discountType", " fixed ")
                .append("discountValue", "10.00").append("minOrderAmount", null)
                .append("startDate", Date.from(Instant.parse("2026-10-01T00:00:00Z")))
                .append("endDate", Date.from(Instant.parse("2026-10-31T00:00:00Z")))
                .append("usageLimit", 0).append("status", " active ");
    }
    private <T> List<T> parallel(int count, IntFunction<T> action) throws Exception {
        try (var executor = Executors.newFixedThreadPool(count)) {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) { final int index = i; futures.add(executor.submit(() -> { start.await(); return action.apply(index); })); }
            start.countDown(); List<T> results = new ArrayList<>();
            for (Future<T> future : futures) results.add(future.get(15, TimeUnit.SECONDS));
            return results;
        }
    }
}
