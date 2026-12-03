package backend.integration;

import backend.App;
import backend.dto.dashboard.*;
import backend.exception.ResourceConflictException;
import backend.model.*;
import backend.model.Order;
import backend.repository.UserRepository;
import backend.service.*;
import backend.tools.DataSchema;
import com.mongodb.client.*;
import jakarta.validation.Validator;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.mongodb.core.*;
import org.springframework.data.mongodb.core.aggregation.*;
import org.springframework.data.mongodb.core.query.Query;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfSystemProperty(named = "mongo.it.uri", matches = "mongodb://127\\.0\\.0\\.1:\\d+")
@EnabledIfSystemProperty(named = "mongo.it.replica", matches = "true")
class DashboardMongoIntegrationTest {
    private MongoClient client;
    private MongoDatabase db;
    private String name;
    private ConfigurableApplicationContext app;
    private DashboardService dashboard;
    @BeforeEach void start() {
        name = "sport_dashboard_it_" + UUID.randomUUID().toString().replace("-", "");
        client = MongoClients.create(System.getProperty("mongo.it.uri")); db = client.getDatabase(name); new DataSchema(db).apply();
        app = new SpringApplicationBuilder(App.class).run("--server.port=0", "--spring.mongodb.uri=" + System.getProperty("mongo.it.uri") + "/" + name,
                "--app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256", "--app.jwt.expiration-ms=60000", "--app.jwt.refresh-expiration-ms=3600000",
                "--app.cloudinary.cloud-name=test", "--app.cloudinary.api-key=test", "--app.cloudinary.api-secret=test", "--app.resend.api-key=test",
                "--app.resend.from-email=test@example.com", "--logging.level.root=WARN", "--spring.main.banner-mode=off");
        dashboard = app.getBean(DashboardService.class);
    }
    @AfterEach void close() {
        if (app != null) app.close();
        if (client != null) { try { if (name == null || !name.matches("sport_dashboard_it_[0-9a-f]{32}")) throw new IllegalStateException("Unsafe test DB"); db.drop(); } finally { client.close(); } }
    }
    private String id(int n) { return "cod_" + String.format("%064x", n); }
    private Date date(String value) { return Date.from(Instant.parse(value)); }
    private Decimal128 money(String value) { return new Decimal128(new BigDecimal(value)); }
    private Document event(String at) { return new Document("status", "COMPLETED").append("actorId", "admin").append("at", date(at)); }
    private Document order(int n, String status, String payment, String created, String completed) {
        return new Document("_id", id(n)).append("schemaVersion", 1).append("version", 0L).append("paymentMethod", "COD").append("currency", "VND")
                .append("userId", "private-owner").append("recipient", new Document("name", "Private Buyer").append("phone", "0901234567").append("address", "Private street"))
                .append("createdAt", date(created)).append("updatedAt", date("2026-12-31T00:00:00Z")).append("status", status).append("paymentStatus", payment)
                .append("items", List.of(new Document("productId", "p").append("productName", "Historical name").append("quantity", 1)
                        .append("unitPrice", money("100000")).append("subtotal", money("100000"))))
                .append("history", completed == null ? List.of(new Document("status", status).append("actorId", "private-owner").append("at", date(created))) : List.of(event(completed)))
                .append("itemsTotal", money("100000")).append("discountAmount", money("10000")).append("shippingFee", money("30000")).append("grandTotal", money("120000"));
    }
    private Document paid(int n, String completed) { return order(n, "COMPLETED", "PAID", "2026-10-01T00:00:00Z", completed); }
    private void insert(Document... documents) { db.getCollection("orders").insertMany(Arrays.asList(documents)); }
    private DashboardRequest range(String from, String to) { var request = new DashboardRequest(); request.setFrom(LocalDate.parse(from)); request.setTo(LocalDate.parse(to)); return request; }
    private DashboardDTO get() { return dashboard.get(range("2026-10-01", "2026-10-04")); }
    @Test void mixedCohortsUseCompletionNotCreationOrUpdatedAtAndDoNotCountCancelledUnpaidOnlineOrLegacyRevenue() {
        var firstPaid = order(5, "COMPLETED", "PAID", "2026-09-29T00:00:00Z", "2026-10-01T01:00:00Z");
        var secondPaid = paid(6, "2026-10-02T23:59:59.999Z").append("itemsTotal", money("200000")).append("discountAmount", money("20000")).append("grandTotal", money("210000"));
        insert(order(1, "PENDING", "UNPAID", "2026-10-01T10:00:00Z", null), order(2, "CONFIRMED", "UNPAID", "2026-10-02T10:00:00Z", null),
                order(3, "SHIPPING", "UNPAID", "2026-10-03T10:00:00Z", null), order(4, "CANCELLED", "PAID", "2026-10-02T10:00:00Z", "2026-10-02T10:00:00Z"),
                firstPaid, secondPaid, order(7, "COMPLETED", "PAID", "2026-10-03T10:00:00Z", "2026-10-04T00:00:00Z"),
                order(8, "COMPLETED", "UNPAID", "2026-10-02T10:00:00Z", "2026-10-02T10:00:00Z"), paid(9, "2026-10-02T00:00:00Z").append("schemaVersion", 0),
                paid(10, "2026-10-02T00:00:00Z").append("paymentMethod", "ONLINE"), paid(11, "2026-10-02T00:00:00Z").append("currency", "USD"));
        var before = db.getCollection("orders").find().into(new ArrayList<>()); var result = get();
        assertThat(result.createdOrderCount()).isEqualTo(7); assertThat(result.createdOrdersByCurrentStatus())
                .containsEntry(OrderStatus.PENDING, 1L).containsEntry(OrderStatus.CONFIRMED, 1L).containsEntry(OrderStatus.SHIPPING, 1L)
                .containsEntry(OrderStatus.COMPLETED, 3L).containsEntry(OrderStatus.CANCELLED, 1L);
        var revenue = result.revenue(); assertThat(revenue.completedOrderCount()).isEqualTo(2);
        assertThat(revenue.itemsTotal()).isEqualByComparingTo("300000"); assertThat(revenue.discountAmount()).isEqualByComparingTo("30000");
        assertThat(revenue.netItemsTotal()).isEqualByComparingTo("270000"); assertThat(revenue.shippingFee()).isEqualByComparingTo("60000");
        assertThat(revenue.collectedTotal()).isEqualByComparingTo("330000"); assertThat(revenue.averageOrderValue()).isEqualByComparingTo("165000.00");
        assertThat(result.daily().stream().map(DashboardDailyDTO::createdOrderCount)).containsExactly(2L, 3L, 2L);
        assertThat(result.daily().stream().map(d -> d.revenue().completedOrderCount())).containsExactly(1L, 1L, 0L);
        assertThat(result.daily().stream().map(d -> d.revenue().collectedTotal()).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(revenue.collectedTotal());
        assertThat(db.getCollection("orders").find().into(new ArrayList<>())).isEqualTo(before);
    }
    @ParameterizedTest @ValueSource(strings = {"created", "completed"})
    void exactUtcHalfOpenBoundariesIncludeStartAndLastMillisecondButExcludeEnd(String field) {
        String[] times = {"2026-09-30T23:59:59.999Z", "2026-10-01T00:00:00Z", "2026-10-03T23:59:59.999Z", "2026-10-04T00:00:00Z"};
        for (int i = 0; i < times.length; i++) {
            if (field.equals("created")) insert(order(i + 1, "PENDING", "UNPAID", times[i], null));
            else insert(paid(i + 1, times[i]));
        }
        var result = get(); assertThat(field.equals("created") ? result.createdOrderCount() : result.revenue().completedOrderCount()).isEqualTo(2);
    }
    @Test void emptyLeapYearAndFutureWindowsReturnBoundedZeroFilledSeries() {
        var leap = dashboard.get(range("2024-01-01", "2025-01-01")); assertThat(leap.daily()).hasSize(366);
        assertThat(leap.daily()).anySatisfy(d -> assertThat(d.date()).isEqualTo(LocalDate.of(2024, 2, 29)));
        assertThat(leap.revenue().averageOrderValue()).isNull(); assertThat(leap.revenue().collectedTotal()).isZero();
        var future = dashboard.get(range("2099-01-01", "2099-01-02")); assertThat(future.daily()).hasSize(1); assertThat(future.createdOrderCount()).isZero();
    }
    @ParameterizedTest @ValueSource(strings = {"absent", "empty", "noCompleted", "duplicate", "nullAt", "stringAt", "notArray"})
    void completedPaidWithUnknownCompletionFailsClosedEvenOutsideRequestedWindow(String kind) {
        Document row = paid(1, "2020-01-01T00:00:00Z");
        switch (kind) {
            case "absent" -> row.remove("history"); case "empty" -> row.put("history", List.of());
            case "noCompleted" -> row.put("history", List.of(new Document("status", "SHIPPING").append("at", date("2020-01-01T00:00:00Z"))));
            case "duplicate" -> row.put("history", List.of(event("2020-01-01T00:00:00Z"), event("2020-01-02T00:00:00Z")));
            case "nullAt" -> row.put("history", List.of(new Document("status", "COMPLETED").append("at", null)));
            case "stringAt" -> row.put("history", List.of(new Document("status", "COMPLETED").append("at", "2020-01-01T00:00:00Z")));
            default -> row.put("history", "corrupt");
        }
        insert(row); assertThatThrownBy(this::get).isInstanceOf(ResourceConflictException.class);
        assertThat(db.getCollection("orders").find().first()).isEqualTo(row);
    }
    @ParameterizedTest @ValueSource(strings = {"missing", "null", "string", "negative", "fraction", "tooMuchDiscount", "wrongTotal", "zeroItems", "nan", "infinity"})
    void invalidMoneyInPeriodCannotBeSilentlyIgnoredByMongoSum(String kind) {
        Document row = paid(1, "2026-10-02T00:00:00Z");
        switch (kind) { case "missing" -> row.remove("itemsTotal"); case "null" -> row.put("itemsTotal", null); case "string" -> row.put("itemsTotal", "100000");
            case "negative" -> row.put("shippingFee", money("-1")); case "fraction" -> row.put("itemsTotal", money("100000.5"));
            case "tooMuchDiscount" -> row.put("discountAmount", money("100001")); case "zeroItems" -> row.put("itemsTotal", money("0"));
            case "nan" -> row.put("itemsTotal", Decimal128.NaN); case "infinity" -> row.put("itemsTotal", Decimal128.POSITIVE_INFINITY);
            default -> row.put("grandTotal", money("999999")); }
        insert(row); assertThatThrownBy(this::get).isInstanceOf(ResourceConflictException.class);
    }
    @Test void moneyOutsideRequestedWindowIsNotMisclassifiedAsInPeriodRevenue() {
        insert(paid(1, "2020-01-01T00:00:00Z").append("itemsTotal", "invalid old total"));
        var result = get(); assertThat(result.revenue().completedOrderCount()).isZero();
    }
    @Test void largeDecimal128AmountsStayExactBeyondDoublePrecisionAndAveragesRoundHalfUp() {
        for (int i = 1; i <= 2; i++) insert(paid(i, "2026-10-02T00:00:00Z").append("itemsTotal", money("10450000000000011"))
                .append("discountAmount", money("10001")).append("grandTotal", money("10450000000020010")));
        var revenue = get().revenue(); assertThat(revenue.itemsTotal()).isEqualByComparingTo("20900000000000022");
        assertThat(revenue.collectedTotal()).isEqualByComparingTo("20900000000040020"); assertThat(revenue.averageOrderValue()).isEqualByComparingTo("10450000000020010.00");
    }
    @Test void averageIsComputedFromTheWindowTotalAndRoundedHalfUpNotFromDailyAverages() {
        for (int i = 1; i <= 3; i++) insert(paid(i, i == 3 ? "2026-10-03T00:00:00Z" : "2026-10-02T00:00:00Z")
                .append("itemsTotal", money(i == 1 ? "1" : "2")).append("discountAmount", money("0"))
                .append("shippingFee", money("0")).append("grandTotal", money(i == 1 ? "1" : "2")));
        assertThat(get().revenue().averageOrderValue()).isEqualByComparingTo("1.67");
    }
    @ParameterizedTest @ValueSource(strings = {"missing", "unknown", "number"})
    void unrecognizedCurrentStatusInCreationCohortFailsClosed(String kind) {
        Document row = order(1, "PENDING", "UNPAID", "2026-10-01T00:00:00Z", null);
        if (kind.equals("missing")) row.remove("status"); else row.put("status", kind.equals("number") ? 123 : "UNKNOWN");
        insert(row); assertThatThrownBy(this::get).isInstanceOf(ResourceConflictException.class);
    }
    @Test void readOnlySnapshotDoesNotMixOrderStatesAcrossConcurrentCompletion() throws Exception {
        insert(order(1, "SHIPPING", "UNPAID", "2026-10-01T00:00:00Z", null));
        CountDownLatch snapshotRead = new CountDownLatch(1), release = new CountDownLatch(1); AtomicBoolean first = new AtomicBoolean(true);
        OrderTransactions gated = new OrderTransactions(app.getBean(MongoTemplate.class)) {
            @Override public <T> T execute(Function<MongoOperations, T> work) {
                return super.execute(real -> {
                    MongoOperations bridge = mock(MongoOperations.class, org.mockito.AdditionalAnswers.delegatesTo(real));
                    doAnswer(call -> { boolean result = real.exists(call.getArgument(0), Order.class);
                        if (first.getAndSet(false)) { snapshotRead.countDown(); if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Writer never finished"); } return result;
                    }).when(bridge).exists(any(Query.class), eq(Order.class));
                    return work.apply(bridge);
                });
            }
        };
        var reading = new DashboardService(gated, Clock.systemUTC(), app.getBean(Validator.class));
        try (var executor = Executors.newSingleThreadExecutor()) {
            var task = executor.submit(() -> reading.get(range("2026-10-01", "2026-10-04")));
            try {
                assertThat(snapshotRead.await(5, TimeUnit.SECONDS)).isTrue();
                var orders = new OrderService(app.getBean(MongoTemplate.class), app.getBean(OrderTransactions.class), app.getBean(CouponService.class),
                        Clock.fixed(Instant.parse("2026-10-03T00:00:00Z"), ZoneOffset.UTC), app.getBean(Validator.class), new BigDecimal("30000"), app.getBean(backend.configure.VnpayProperties.class));
                orders.changeStatus("admin", id(1), OrderStatus.COMPLETED, true);
            } finally { release.countDown(); }
            var old = task.get(15, TimeUnit.SECONDS); assertThat(old.createdOrdersByCurrentStatus().get(OrderStatus.SHIPPING)).isEqualTo(1L); assertThat(old.revenue().completedOrderCount()).isZero();
        }
        var fresh = get(); assertThat(fresh.createdOrdersByCurrentStatus().get(OrderStatus.COMPLETED)).isEqualTo(1L); assertThat(fresh.revenue().completedOrderCount()).isEqualTo(1);
    }
    @Test void schemaIndexesAreIdempotentAndDoNotBackfillLegacyOrInventCompletionDates() {
        Document legacy = new Document("_id", "old").append("orderDate", "unknown").append("status", "COMPLETED"); insert(legacy);
        new DataSchema(db).apply(); new DataSchema(db).apply(); assertThat(db.getCollection("orders").find().first()).isEqualTo(legacy);
        assertThat(db.getCollection("orders").listIndexes().into(new ArrayList<>()).stream().map(d -> d.getString("name")))
                .contains("ix_orders_dashboard_created_v1", "ix_orders_dashboard_completed_v1");
        assertThat(get().createdOrderCount()).isZero();
    }
    @Test void realJwtProtectsAggregatesAndHttpNeverExposesOrderOrBuyerPii() throws Exception {
        insert(paid(1, "2026-10-02T00:00:00Z"));
        String user = token("customer", UserEnum.USER), admin = token("admin", UserEnum.ADMIN);
        assertThat(http(null, "").statusCode()).isEqualTo(401); assertThat(http(user, "").statusCode()).isEqualTo(403);
        var response = http(admin, "?from=2026-10-01&to=2026-10-04&userId=forged&status=PENDING");
        assertThat(response.statusCode()).isEqualTo(200); assertThat(response.body()).contains("\"completedOrderCount\":1", "\"collectedTotal\":120000", "\"timeZone\":\"UTC\"")
                .doesNotContain(id(1), "private-owner", "Private Buyer", "Private street", "0901234567", "recipient", "actorId", "history", "idempotencyKey");
    }
    private String token(String id, UserEnum role) {
        var user = app.getBean(UserRepository.class).save(User.builder().id(id).email(id + "@example.com").role(role).status(UserStatus.ACTIVE).build()); return app.getBean(JwtService.class).generateToken(user);
    }
    private HttpResponse<String> http(String token, String query) throws Exception {
        int port = ((WebServerApplicationContext) app).getWebServer().getPort(); var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/admin/dashboard" + query)).timeout(Duration.ofSeconds(15));
        if (token != null) request.header("Authorization", "Bearer " + token); return HttpClient.newHttpClient().send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }
}
