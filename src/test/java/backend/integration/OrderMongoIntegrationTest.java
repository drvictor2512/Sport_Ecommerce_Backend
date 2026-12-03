package backend.integration;

import backend.App;
import backend.dto.cart.AddCartItemRequest;
import backend.dto.order.*;
import backend.exception.*;
import backend.model.*;
import backend.model.Order;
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
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.mongodb.core.*;
import org.springframework.data.mongodb.core.query.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@EnabledIfSystemProperty(named = "mongo.it.replica", matches = "true")
class OrderMongoIntegrationTest {
    private MongoClient client;
    private MongoDatabase db;
    private String name;
    private ConfigurableApplicationContext app;
    private CartService carts;
    private OrderService orders;

    @BeforeEach
    void start() {
        name = "sport_order_it_" + UUID.randomUUID().toString().replace("-", "");
        client = MongoClients.create(System.getProperty("mongo.it.uri")); db = client.getDatabase(name);
        db.getCollection("products").insertMany(List.of(product("p1", 5), product("p2", 5)));
        db.getCollection("coupons").insertOne(new Document("_id", "c1").append("code", "SALE").append("codeKey", "SALE")
                .append("version", 0L).append("discountType", "PERCENT").append("discountValue", decimal("10.5"))
                .append("minOrderAmount", decimal("100000")).append("maxDiscountAmount", decimal("25000"))
                .append("startDate", Date.from(Instant.parse("2020-01-01T00:00:00Z")))
                .append("endDate", Date.from(Instant.parse("2099-01-01T00:00:00Z")))
                .append("usageLimit", 1).append("usedCount", 0).append("status", "ACTIVE"));
        new DataSchema(db).apply();
        app = new SpringApplicationBuilder(App.class).run("--server.port=0", "--spring.mongodb.uri=" + System.getProperty("mongo.it.uri") + "/" + name,
                "--app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256", "--app.jwt.expiration-ms=60000",
                "--app.jwt.refresh-expiration-ms=3600000", "--app.cloudinary.cloud-name=test-cloud", "--app.cloudinary.api-key=test-key",
                "--app.cloudinary.api-secret=test-secret", "--app.resend.api-key=test-key", "--app.resend.from-email=test@example.com",
                "--logging.level.root=WARN", "--spring.main.banner-mode=off");
        carts = app.getBean(CartService.class); orders = app.getBean(OrderService.class);
    }
    @AfterEach
    void close() {
        if (app != null) app.close();
        if (client != null) {
            try {
                if (name == null || !name.matches("sport_order_it_[0-9a-f]{32}")) throw new IllegalStateException("Unsafe test DB");
                client.getDatabase("admin").runCommand(new Document("configureFailPoint", "failCommand").append("mode", "off"));
                db.drop();
            } finally { client.close(); }
        }
    }
    private Document product(String id, int stock) {
        return new Document("_id", id).append("name", "Sports " + id).append("price", decimal("100001"))
                .append("version", 0L).append("status", "ACTIVE").append("stockQuantity", stock);
    }
    private Decimal128 decimal(String value) { return new Decimal128(new BigDecimal(value)); }
    private CheckoutRequest request(String user, String coupon) {
        return new CheckoutRequest(carts.getCart(user).cartVersion(), new ShippingRecipient("Buyer", "0901234567", "123 Test Street"), coupon);
    }
    private Document productDoc(String id) { return db.getCollection("products").find(new Document("_id", id)).first(); }
    private int stock(String id) { return productDoc(id).getInteger("stockQuantity"); }
    private int used() { return db.getCollection("coupons").find().first().getInteger("usedCount"); }
    private OrderService service(OrderTransactions transactions) {
        return new OrderService(app.getBean(MongoTemplate.class), transactions, app.getBean(CouponService.class),
                Clock.systemUTC(), app.getBean(Validator.class), new BigDecimal("30000"), app.getBean(backend.configure.VnpayProperties.class));
    }

    @Test
    void checkoutSnapshotsServerMoneyClearsCartAndReplaysEvenAfterCatalogAndCartChange() {
        carts.addItem("alice", new AddCartItemRequest("p1", 2));
        var request = request("alice", " sale ");
        var result = orders.checkout("alice", "intent-1", request);
        OrderDTO order = result.order();
        assertThat(result.replayed()).isFalse();
        assertThat(order.itemsTotal()).isEqualByComparingTo("200002");
        assertThat(order.discountAmount()).isEqualByComparingTo("21000");
        assertThat(order.shippingFee()).isEqualByComparingTo("30000");
        assertThat(order.grandTotal()).isEqualByComparingTo("209002");
        assertThat(order.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.paymentStatus()).isEqualTo(PaymentStatus.UNPAID);
        assertThat(stock("p1")).isEqualTo(3); assertThat(used()).isEqualTo(1);
        assertThat(carts.getCart("alice").items()).isEmpty();
        assertThat(carts.getCart("alice").cartVersion()).isEqualTo(request.cartVersion() + 1);
        Document stored = db.getCollection("orders").find().first();
        assertThat(stored.get("itemsTotal")).isInstanceOf(Decimal128.class);
        assertThat(stored.getList("items", Document.class).getFirst().get("unitPrice")).isInstanceOf(Decimal128.class);
        db.getCollection("products").updateOne(new Document("_id", "p1"), new Document("$set", new Document("price", decimal("999999"))));
        db.getCollection("coupons").updateOne(new Document("_id", "c1"), new Document("$set", new Document("status", "INACTIVE")));
        carts.addItem("alice", new AddCartItemRequest("p2", 1));
        var replay = orders.checkout("alice", "intent-1", request);
        assertThat(replay.replayed()).isTrue(); assertThat(replay.order()).isEqualTo(order);
        assertThat(orders.get("alice", order.id(), false)).isEqualTo(order);
        assertThat(db.getCollection("orders").countDocuments()).isEqualTo(1);
        assertThat(carts.getCart("alice").totalQuantity()).isEqualTo(1);
        assertThat(stock("p1")).isEqualTo(3); assertThat(used()).isEqualTo(1);
        assertThatThrownBy(() -> orders.checkout("alice", "intent-1", new CheckoutRequest(request.cartVersion(),
                new ShippingRecipient("Other", "0901234567", "123 Test Street"), "SALE"))).isInstanceOf(ResourceConflictException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"fraction", "missing", "hidden", "deleted", "stock", "staleCart", "empty", "badCoupon", "minCoupon", "capCoupon"})
    void invalidCheckoutNeverPartiallyWrites(String kind) {
        carts.addItem("alice", new AddCartItemRequest("p1", 1));
        var request = request("alice", null);
        switch (kind) {
            case "fraction" -> db.getCollection("products").updateOne(new Document("_id", "p1"), new Document("$set", new Document("price", decimal("10.1234"))));
            case "missing" -> db.getCollection("products").deleteOne(new Document("_id", "p1"));
            case "hidden" -> db.getCollection("products").updateOne(new Document("_id", "p1"), new Document("$set", new Document("status", "INACTIVE")));
            case "deleted" -> db.getCollection("products").updateOne(new Document("_id", "p1"), new Document("$set", new Document("deletedAt", new Date())));
            case "stock" -> db.getCollection("products").updateOne(new Document("_id", "p1"), new Document("$set", new Document("stockQuantity", 0)));
            case "staleCart" -> carts.addItem("alice", new AddCartItemRequest("p2", 1));
            case "empty" -> carts.clearCart("alice");
            case "badCoupon" -> request = new CheckoutRequest(request.cartVersion(), request.recipient(), "MISSING");
            case "minCoupon" -> {
                db.getCollection("coupons").updateOne(new Document("_id", "c1"), new Document("$set", new Document("minOrderAmount", decimal("200000"))));
                request = new CheckoutRequest(request.cartVersion(), request.recipient(), "SALE");
            }
            case "capCoupon" -> {
                db.getCollection("coupons").updateOne(new Document("_id", "c1"), new Document("$unset", new Document("maxDiscountAmount", "")));
                request = new CheckoutRequest(request.cartVersion(), request.recipient(), "SALE");
            }
        }
        List<Document> products = db.getCollection("products").find().into(new ArrayList<>());
        Document cart = db.getCollection("carts").find().first();
        CheckoutRequest invalid = request;
        assertThatThrownBy(() -> orders.checkout("alice", "invalid", invalid)).isInstanceOfAny(ResourceConflictException.class, CouponNotApplicableException.class);
        assertThat(db.getCollection("orders").countDocuments()).isZero(); assertThat(used()).isZero();
        assertThat(db.getCollection("products").find().into(new ArrayList<>())).isEqualTo(products);
        assertThat(db.getCollection("carts").find().first()).isEqualTo(cart);
    }

    @ParameterizedTest
    @ValueSource(strings = {"afterProduct", "afterCoupon", "afterCart"})
    void injectedMidTransactionFailureRollsBackAllResources(String point) {
        carts.addItem("alice", new AddCartItemRequest("p1", 1));
        CheckoutRequest request = request("alice", "SALE");
        OrderTransactions injected = new OrderTransactions(app.getBean(MongoTemplate.class)) {
            @Override public <T> T execute(Function<MongoOperations, T> work) {
                return super.execute(real -> {
                    MongoOperations fault = mock(MongoOperations.class, org.mockito.AdditionalAnswers.delegatesTo(real));
                    doAnswer(call -> {
                        Class<?> type = call.getArgument(2);
                        var result = real.updateFirst(call.getArgument(0), call.getArgument(1), type);
                        if ((point.equals("afterProduct") && type == Product.class) || (point.equals("afterCoupon") && type == Coupon.class)
                                || (point.equals("afterCart") && type == Cart.class)) throw new ResourceConflictException("Injected rollback");
                        return result;
                    }).when(fault).updateFirst(any(Query.class), any(UpdateDefinition.class), any(Class.class));
                    return work.apply(fault);
                });
            }
        };
        assertThatThrownBy(() -> service(injected).checkout("alice", "rollback", request)).hasMessage("Injected rollback");
        assertThat(stock("p1")).isEqualTo(5); assertThat(used()).isZero();
        assertThat(db.getCollection("orders").countDocuments()).isZero();
        assertThat(carts.getCart("alice").totalQuantity()).isEqualTo(1);
        assertThat(carts.getCart("alice").cartVersion()).isEqualTo(request.cartVersion());
        assertThat(orders.checkout("alice", "rollback", request).replayed()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"lastStock", "lastCoupon", "sameKey", "sameCart"})
    void concurrentCheckoutsNeverOversellOverspendOrDuplicate(String kind) throws Exception {
        if (kind.equals("lastStock")) db.getCollection("products").updateOne(new Document("_id", "p1"), new Document("$set", new Document("stockQuantity", 1)));
        carts.addItem("alice", new AddCartItemRequest("p1", 1));
        boolean sameUser = kind.equals("sameKey") || kind.equals("sameCart");
        String secondUser = sameUser ? "alice" : "bob";
        if (!sameUser) carts.addItem("bob", new AddCartItemRequest(kind.equals("lastCoupon") ? "p2" : "p1", 1));
        var first = request("alice", kind.equals("lastCoupon") ? "SALE" : null);
        var second = request(secondUser, kind.equals("lastCoupon") ? "SALE" : null);
        CountDownLatch snapshots = new CountDownLatch(2);
        AtomicInteger reads = new AtomicInteger();
        OrderTransactions gated = new OrderTransactions(app.getBean(MongoTemplate.class)) {
            @Override public <T> T execute(Function<MongoOperations, T> work) {
                return super.execute(real -> {
                    MongoOperations delayed = mock(MongoOperations.class, org.mockito.AdditionalAnswers.delegatesTo(real));
                    doAnswer(call -> {
                        var found = real.find(call.getArgument(0), Product.class);
                        if (reads.incrementAndGet() <= 2) {
                            snapshots.countDown();
                            if (!snapshots.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Missing competing snapshot");
                        }
                        return found;
                    }).when(delayed).find(any(Query.class), eq(Product.class));
                    return work.apply(delayed);
                });
            }
        };
        var racing = service(gated);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> attempt(racing, "alice", "race-a", first));
            var b = executor.submit(() -> attempt(racing, secondUser, kind.equals("sameKey") ? "race-a" : "race-b", second));
            Object x = a.get(25, TimeUnit.SECONDS), y = b.get(25, TimeUnit.SECONDS);
            if (kind.equals("sameKey")) {
                assertThat(x).isInstanceOf(OrderService.CheckoutResult.class); assertThat(y).isInstanceOf(OrderService.CheckoutResult.class);
                var r1 = (OrderService.CheckoutResult) x; var r2 = (OrderService.CheckoutResult) y;
                assertThat(r1.order().id()).isEqualTo(r2.order().id()); assertThat(r1.replayed()).isNotEqualTo(r2.replayed());
            } else {
                assertThat(List.of(x, y).stream().filter(v -> v instanceof OrderService.CheckoutResult).count()).isEqualTo(1);
                assertThat(List.of(x, y).stream().filter(v -> v instanceof ResourceConflictException || v instanceof CouponNotApplicableException).count()).isEqualTo(1);
            }
        }
        assertThat(db.getCollection("orders").countDocuments()).isEqualTo(1);
        assertThat(stock("p1") + stock("p2")).isEqualTo(kind.equals("lastStock") ? 5 : 9);
        assertThat(used()).isEqualTo(kind.equals("lastCoupon") ? 1 : 0);
    }
    private Object attempt(OrderService service, String user, String key, CheckoutRequest request) {
        try { return service.checkout(user, key, request); }
        catch (ResourceConflictException | CouponNotApplicableException e) { return e; }
    }

    @Test
    void cancelRestoresOnceWithoutRevivingDeletedProductOrRestoringOldCart() throws Exception {
        carts.addItem("alice", new AddCartItemRequest("p1", 2));
        String id = orders.checkout("alice", "cancel-intent", request("alice", "SALE")).order().id();
        db.getCollection("products").updateOne(new Document("_id", "p1"), new Document("$set", new Document("status", "INACTIVE").append("deletedAt", new Date())));
        carts.addItem("alice", new AddCartItemRequest("p2", 1));
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> orders.cancel("alice", id, false));
            var b = executor.submit(() -> orders.cancel("alice", id, false));
            assertThat(a.get(25, TimeUnit.SECONDS).status()).isEqualTo(OrderStatus.CANCELLED);
            assertThat(b.get(25, TimeUnit.SECONDS).status()).isEqualTo(OrderStatus.CANCELLED);
        }
        assertThat(stock("p1")).isEqualTo(5); assertThat(used()).isZero();
        assertThat(productDoc("p1").getString("status")).isEqualTo("INACTIVE"); assertThat(productDoc("p1").getDate("deletedAt")).isNotNull();
        assertThat(carts.getCart("alice").items().getFirst().productId()).isEqualTo("p2");
        OrderDTO order = orders.get("alice", id, false);
        assertThat(order.history()).hasSize(2); assertThat(order.paymentStatus()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(db.getCollection("coupons").find().first().getBoolean("hasBeenUsed")).isTrue();
        assertThatThrownBy(() -> app.getBean(CouponService.class).deleteCoupon("c1", "admin")).isInstanceOf(ResourceConflictException.class);
        assertThatThrownBy(() -> orders.cancel("bob", id, false)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(orders.cancel("alice", id, false)).isEqualTo(order);
    }

    @Test
    void lifecycleOnlyAllowsForwardTransitionsAndOwnerScopedReadsAndLists() {
        carts.addItem("alice", new AddCartItemRequest("p1", 1));
        String id = orders.checkout("alice", "lifecycle", request("alice", null)).order().id();
        assertThatThrownBy(() -> orders.changeStatus("admin", id, OrderStatus.SHIPPING, true)).isInstanceOf(ResourceConflictException.class);
        var confirmed = orders.changeStatus("admin", id, OrderStatus.CONFIRMED, true);
        assertThatThrownBy(() -> orders.cancel("alice", id, false)).isInstanceOf(ResourceConflictException.class);
        assertThat(orders.changeStatus("admin", id, OrderStatus.CONFIRMED, true)).isEqualTo(confirmed);
        orders.changeStatus("admin", id, OrderStatus.SHIPPING, true);
        assertThatThrownBy(() -> orders.cancel("admin", id, true)).isInstanceOf(ResourceConflictException.class);
        var complete = orders.changeStatus("admin", id, OrderStatus.COMPLETED, true);
        assertThat(complete.paymentStatus()).isEqualTo(PaymentStatus.PAID); assertThat(complete.history()).hasSize(4);
        assertThat(stock("p1")).isEqualTo(4);
        assertThatThrownBy(() -> orders.get("bob", id, false)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(orders.get("admin", id, true)).isEqualTo(complete);
        assertThat(orders.list("alice", false, new OrderSearchRequest()).totalElements()).isEqualTo(1);
        assertThat(orders.list("bob", false, new OrderSearchRequest()).totalElements()).isZero();
        var query = new OrderSearchRequest(); query.setStatus(OrderStatus.PENDING);
        assertThat(orders.list("admin", true, query).content()).isEmpty();
        // Legacy status/date layouts are excluded, not mapped as new COD or rewritten.
        Document legacy = new Document("_id", "legacy").append("status", "OLD_STATUS").append("createdAt", "old-date");
        db.getCollection("orders").insertOne(legacy);
        assertThat(orders.list("admin", true, new OrderSearchRequest()).totalElements()).isEqualTo(1);
        assertThat(db.getCollection("orders").find(new Document("_id", "legacy")).first()).isEqualTo(legacy);
    }

    @Test
    void failedCancelRollsBackOrderAndAllRestoredStock() {
        carts.addItem("alice", new AddCartItemRequest("p1", 1));
        carts.addItem("alice", new AddCartItemRequest("p2", 1));
        var order = orders.checkout("alice", "broken-refund", request("alice", "SALE")).order();
        db.getCollection("products").deleteOne(new Document("_id", "p2"));
        assertThatThrownBy(() -> orders.cancel("alice", order.id(), false)).isInstanceOf(ResourceConflictException.class);
        assertThat(stock("p1")).isEqualTo(4); assertThat(used()).isEqualTo(1);
        assertThat(orders.get("alice", order.id(), false)).isEqualTo(order);
    }

    @Test
    void adminMayCancelConfirmedOnceAndFreedCouponCanBeUsedByAnotherOrder() {
        carts.addItem("alice", new AddCartItemRequest("p1", 1));
        var order = orders.checkout("alice", "confirmed-cancel", request("alice", "SALE")).order();
        orders.changeStatus("admin", order.id(), OrderStatus.CONFIRMED, true);
        assertThat(orders.cancel("admin", order.id(), true).status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(stock("p1")).isEqualTo(5); assertThat(used()).isZero();
        carts.addItem("bob", new AddCartItemRequest("p2", 1));
        orders.checkout("bob", "second-coupon-use", request("bob", "SALE"));
        orders.cancel("admin", order.id(), true);
        assertThat(used()).isEqualTo(1); assertThat(stock("p2")).isEqualTo(4);
    }

    @Test
    void unknownCommitLabelRetriesCommitWithoutRepeatingReservation() {
        carts.addItem("alice", new AddCartItemRequest("p1", 1));
        var request = request("alice", "SALE");
        client.getDatabase("admin").runCommand(new Document("configureFailPoint", "failCommand")
                .append("mode", new Document("times", 1)).append("data", new Document("failCommands", List.of("commitTransaction"))
                        .append("errorCode", 91).append("errorLabels", List.of("UnknownTransactionCommitResult"))));
        var result = orders.checkout("alice", "commit-uncertain", request);
        assertThat(result.replayed()).isFalse();
        assertThat(stock("p1")).isEqualTo(4); assertThat(used()).isEqualTo(1);
        assertThat(db.getCollection("orders").countDocuments()).isEqualTo(1);
        assertThat(orders.checkout("alice", "commit-uncertain", request).replayed()).isTrue();
    }

    @Test
    void checkoutIncrementsVersionsSoStaleAdminSavesCannotOverwriteStockOrCouponCounter() {
        var products = app.getBean(backend.repository.ProductRepository.class);
        var coupons = app.getBean(backend.repository.CouponRepository.class);
        Product staleProduct = products.findById("p1").orElseThrow();
        Coupon staleCoupon = coupons.findById("c1").orElseThrow();
        carts.addItem("alice", new AddCartItemRequest("p1", 1));
        orders.checkout("alice", "versions", request("alice", "SALE"));
        staleProduct.setName("Stale edit"); staleCoupon.setCode("OTHER");
        assertThatThrownBy(() -> products.save(staleProduct)).isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
        assertThatThrownBy(() -> coupons.save(staleCoupon)).isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
        assertThat(stock("p1")).isEqualTo(4); assertThat(used()).isEqualTo(1);
    }

    @Test
    void objectIdCatalogReferencesWorkInStockDecrementAndCancellation() {
        var objectId = new org.bson.types.ObjectId();
        db.getCollection("products").insertOne(product("temp", 5).append("_id", objectId));
        String id = objectId.toHexString();
        carts.addItem("alice", new AddCartItemRequest(id, 2));
        var order = orders.checkout("alice", "object-id", request("alice", null)).order();
        assertThat(db.getCollection("products").find(new Document("_id", objectId)).first().getInteger("stockQuantity")).isEqualTo(3);
        orders.cancel("alice", order.id(), false);
        assertThat(db.getCollection("products").find(new Document("_id", objectId)).first().getInteger("stockQuantity")).isEqualTo(5);
    }

    @ParameterizedTest
    @ValueSource(strings = {"cancelFirst", "shippingFirst"})
    void cancelVersusShippingCannotBothCommit(String winner) throws Exception {
        carts.addItem("alice", new AddCartItemRequest("p1", 1));
        var order = orders.checkout("alice", "transition-race", request("alice", "SALE")).order();
        orders.changeStatus("admin", order.id(), OrderStatus.CONFIRMED, true);
        CountDownLatch stale = new CountDownLatch(1), done = new CountDownLatch(1);
        AtomicInteger reads = new AtomicInteger();
        OrderTransactions gated = new OrderTransactions(app.getBean(MongoTemplate.class)) {
            @Override public <T> T execute(Function<MongoOperations, T> work) {
                return super.execute(real -> {
                    var delayed = mock(MongoOperations.class, org.mockito.AdditionalAnswers.delegatesTo(real));
                    doAnswer(call -> {
                        var found = real.findOne(call.getArgument(0), Order.class);
                        if (reads.incrementAndGet() == 1) {
                            stale.countDown();
                            if (!done.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Missing winner");
                        }
                        return found;
                    }).when(delayed).findOne(any(Query.class), eq(Order.class));
                    return work.apply(delayed);
                });
            }
        };
        var slow = service(gated);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var future = executor.submit(() -> slow.changeStatus("admin", order.id(),
                    winner.equals("cancelFirst") ? OrderStatus.SHIPPING : OrderStatus.CANCELLED, true));
            try {
                assertThat(stale.await(10, TimeUnit.SECONDS)).isTrue();
                orders.changeStatus("admin", order.id(), winner.equals("cancelFirst") ? OrderStatus.CANCELLED : OrderStatus.SHIPPING, true);
            } finally { done.countDown(); }
            assertThatThrownBy(() -> future.get(25, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(ResourceConflictException.class);
        }
        var result = orders.get("alice", order.id(), false);
        assertThat(result.status()).isEqualTo(winner.equals("cancelFirst") ? OrderStatus.CANCELLED : OrderStatus.SHIPPING);
        assertThat(stock("p1")).isEqualTo(winner.equals("cancelFirst") ? 5 : 4);
        assertThat(used()).isEqualTo(winner.equals("cancelFirst") ? 0 : 1);
        assertThat(result.history()).hasSize(3);
    }

    @Test
    void realJwtHttpCheckoutAndReplayEnforceOwnershipAndNeverTrustTotals() throws Exception {
        var users = app.getBean(backend.repository.UserRepository.class);
        var jwt = app.getBean(JwtService.class);
        var alice = users.save(User.builder().id("alice").email("alice@example.com").role(UserEnum.USER).status(UserStatus.ACTIVE).build());
        var bob = users.save(User.builder().id("bob").email("bob@example.com").role(UserEnum.USER).status(UserStatus.ACTIVE).build());
        var admin = users.save(User.builder().id("admin").email("admin@example.com").role(UserEnum.ADMIN).status(UserStatus.ACTIVE).build());
        String a = jwt.generateToken(alice), b = jwt.generateToken(bob), root = jwt.generateToken(admin);
        int port = ((org.springframework.boot.web.server.context.WebServerApplicationContext) app).getWebServer().getPort();
        carts.addItem("alice", new AddCartItemRequest("p1", 1));
        String body = "{\"cartVersion\":" + carts.getCart("alice").cartVersion()
                + ",\"recipient\":{\"name\":\"Buyer\",\"phone\":\"0901234567\",\"address\":\"123 Test Street\"},\"couponCode\":\"SALE\",\"userId\":\"bob\",\"grandTotal\":0,\"shippingFee\":0}";
        assertThat(http(port, "POST", "/api/orders/checkout", null, "http-intent", body).statusCode()).isEqualTo(401);
        assertThat(http(port, "POST", "/api/orders/checkout", a, null, body).statusCode()).isEqualTo(400);
        var created = http(port, "POST", "/api/orders/checkout", a, "http-intent", body);
        assertThat(created.statusCode()).isEqualTo(201);
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var data = json.readTree(created.body()).path("data"); String id = data.path("id").asText();
        assertThat(data.path("grandTotal").decimalValue()).isEqualByComparingTo("119501");
        assertThat(data.path("requestHash").isMissingNode()).isTrue();
        assertThat(http(port, "POST", "/api/orders/checkout", a, "http-intent", body).statusCode()).isEqualTo(200);
        assertThat(http(port, "GET", "/api/orders/" + id, b, null, null).statusCode()).isEqualTo(404);
        assertThat(http(port, "POST", "/api/orders/" + id + "/cancel", b, null, null).statusCode()).isEqualTo(404);
        assertThat(http(port, "GET", "/api/admin/orders", b, null, null).statusCode()).isEqualTo(403);
        assertThat(http(port, "GET", "/api/orders/" + id, root, null, null).statusCode()).isEqualTo(200);
        assertThat(http(port, "GET", "/api/admin/orders", root, null, null).statusCode()).isEqualTo(200);
        assertThat(json.readTree(http(port, "GET", "/api/orders", b, null, null).body()).path("data").path("totalElements").asInt()).isZero();
        assertThat(http(port, "POST", "/api/orders/" + id + "/cancel", a, null, null).statusCode()).isEqualTo(200);
        var replay = http(port, "POST", "/api/orders/checkout", a, "http-intent", body);
        assertThat(replay.statusCode()).isEqualTo(200); assertThat(json.readTree(replay.body()).path("data").path("status").asText()).isEqualTo("CANCELLED");
        assertThat(stock("p1")).isEqualTo(5); assertThat(used()).isZero(); assertThat(db.getCollection("orders").countDocuments()).isEqualTo(1);
    }
    private java.net.http.HttpResponse<String> http(int port, String method, String path, String token, String key, String body) throws Exception {
        var builder = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(20));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (key != null) builder.header("Idempotency-Key", key);
        if (body != null) builder.header("Content-Type", "application/json");
        return java.net.http.HttpClient.newHttpClient().send(builder.method(method, body == null ? java.net.http.HttpRequest.BodyPublishers.noBody()
                : java.net.http.HttpRequest.BodyPublishers.ofString(body)).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
    }
}
