package backend.integration;

import backend.App;
import backend.dto.cart.AddCartItemRequest;
import backend.dto.order.CheckoutRequest;
import backend.dto.review.*;
import backend.exception.*;
import backend.model.*;
import backend.model.Order;
import backend.repository.UserRepository;
import backend.service.*;
import backend.tools.DataSchema;
import com.mongodb.client.*;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import jakarta.validation.Validator;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@EnabledIfSystemProperty(named = "mongo.it.uri", matches = "mongodb://127\\.0\\.0\\.1:\\d+")
@EnabledIfSystemProperty(named = "mongo.it.replica", matches = "true")
class ReviewMongoIntegrationTest {
    private static final String ORDER = "cod_" + "a".repeat(64);
    private static final Instant FIXED_TIME = Instant.parse("2026-10-05T00:00:00.123Z");
    private MongoClient client;
    private MongoDatabase db;
    private String name;
    private ConfigurableApplicationContext app;
    private ReviewService reviews;

    @BeforeEach void start() {
        name = "sport_review_it_" + UUID.randomUUID().toString().replace("-", "");
        client = MongoClients.create(System.getProperty("mongo.it.uri")); db = client.getDatabase(name);
        db.getCollection("products").insertOne(new Document("_id", "p").append("name", "Racket").append("price", new Decimal128(new BigDecimal("10000")))
                .append("stockQuantity", 20).append("status", "ACTIVE").append("version", 0L));
        db.getCollection("orders").insertOne(order(ORDER));
        new DataSchema(db).apply();
        app = new SpringApplicationBuilder(App.class).run("--server.port=0", "--spring.mongodb.uri=" + System.getProperty("mongo.it.uri") + "/" + name,
                "--app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256", "--app.jwt.expiration-ms=60000",
                "--app.jwt.refresh-expiration-ms=3600000", "--app.cloudinary.cloud-name=test-cloud", "--app.cloudinary.api-key=test-key",
                "--app.cloudinary.api-secret=test-secret", "--app.resend.api-key=test-key", "--app.resend.from-email=test@example.com",
                "--logging.level.root=WARN", "--spring.main.banner-mode=off");
        reviews = app.getBean(ReviewService.class);
    }
    @AfterEach void close() {
        if (app != null) app.close();
        if (client != null) {
            try {
                if (name == null || !name.matches("sport_review_it_[0-9a-f]{32}")) throw new IllegalStateException("Unsafe test DB");
                db.drop();
            } finally { client.close(); }
        }
    }
    private Document order(String id) {
        return new Document("_id", id).append("schemaVersion", 1).append("userId", "alice").append("status", "COMPLETED")
                .append("paymentStatus", "PAID").append("version", 0L).append("items", List.of(new Document("productId", "p")
                        .append("productName", "Snapshot name").append("quantity", 2).append("unitPrice", new Decimal128(new BigDecimal("10000")))
                        .append("subtotal", new Decimal128(new BigDecimal("20000")))));
    }
    private ReviewDTO create(int rating) { return reviews.create("alice", ORDER, "p", new CreateReviewRequest(rating, " Nice ")); }
    private Document stored(String id) { return db.getCollection("reviews").find(new Document("_id", id)).first(); }

    @Test void actualCodCheckoutCompletionEnablesReviewWithoutMutatingOrderStockOrCart() {
        var carts = app.getBean(CartService.class); var orders = app.getBean(OrderService.class);
        carts.addItem("alice", new AddCartItemRequest("p", 2));
        var request = new CheckoutRequest(carts.getCart("alice").cartVersion(), new ShippingRecipient("Buyer", "0901234567", "123 Test Street"), null);
        String id = orders.checkout("alice", "review-purchase", request).order().id();
        assertThatThrownBy(() -> reviews.create("alice", id, "p", new CreateReviewRequest(5, null))).isInstanceOf(ResourceConflictException.class);
        orders.changeStatus("admin", id, OrderStatus.CONFIRMED, true);
        orders.changeStatus("admin", id, OrderStatus.SHIPPING, true);
        orders.changeStatus("admin", id, OrderStatus.COMPLETED, true);
        Document orderBefore = db.getCollection("orders").find(new Document("_id", id)).first();
        Document productBefore = db.getCollection("products").find().first(), cartBefore = db.getCollection("carts").find().first();
        var result = reviews.create("alice", id, "p", new CreateReviewRequest(5, null));
        assertThat(result.orderId()).isEqualTo(id); assertThat(result.version()).isZero();
        assertThat(db.getCollection("orders").find(new Document("_id", id)).first()).isEqualTo(orderBefore);
        assertThat(db.getCollection("products").find().first()).isEqualTo(productBefore);
        assertThat(db.getCollection("carts").find().first()).isEqualTo(cartBefore);
    }

    @ParameterizedTest @ValueSource(strings = {"visible", "hidden", "deleted"})
    void uniquePairIncludesHiddenAndDeletedTombstonesButAnotherOrderCanReview(String state) {
        ReviewDTO created = create(5);
        if (state.equals("hidden")) reviews.hide("moderator", created.id(), new HideReviewRequest(0L, "Spam"));
        if (state.equals("deleted")) reviews.delete("alice", created.id(), 0L);
        Document before = stored(created.id());
        assertThatThrownBy(() -> create(1)).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        assertThat(stored(created.id())).isEqualTo(before);
        String another = "cod_" + "b".repeat(64); db.getCollection("orders").insertOne(order(another));
        assertThat(reviews.create("alice", another, "p", new CreateReviewRequest(4, null)).id()).isNotEqualTo(created.id());
        assertThat(db.getCollection("reviews").countDocuments()).isEqualTo(2);
    }

    @ParameterizedTest @ValueSource(strings = {"otherOwner", "shipping", "cancelled", "unpaid", "legacy", "missing", "wrongItem", "alias"})
    void invalidPurchaseCannotCreateReview(String kind) {
        var changes = new Document();
        switch (kind) {
            case "otherOwner" -> changes.put("userId", "victim");
            case "shipping" -> changes.put("status", "SHIPPING");
            case "cancelled" -> changes.put("status", "CANCELLED");
            case "unpaid" -> changes.put("paymentStatus", "UNPAID");
            case "legacy" -> changes.put("schemaVersion", 0);
            case "wrongItem" -> {
                Document item = order(ORDER).getList("items", Document.class).getFirst();
                item.put("productId", "other");
                changes.put("items", List.of(item));
            }
        }
        if (!changes.isEmpty()) db.getCollection("orders").updateOne(new Document("_id", ORDER), new Document("$set", changes));
        if (kind.equals("missing")) db.getCollection("orders").deleteOne(new Document("_id", ORDER));
        var before = db.getCollection("orders").find().into(new ArrayList<>());
        assertThatThrownBy(() -> reviews.create("alice", ORDER, kind.equals("alias") ? "P" : "p", new CreateReviewRequest(5, null)))
                .isInstanceOfAny(ResourceNotFoundException.class, ResourceConflictException.class);
        assertThat(db.getCollection("reviews").countDocuments()).isZero();
        assertThat(db.getCollection("orders").find().into(new ArrayList<>())).isEqualTo(before);
    }

    @Test void twoCreatorsWithTheSameEligibilitySnapshotOnlyInsertOnce() throws Exception {
        var barrier = new CyclicBarrier(2); MongoTemplate real = app.getBean(MongoTemplate.class);
        MongoTemplate gated = mock(MongoTemplate.class, delegatesTo(real));
        doAnswer(call -> { var order = real.findOne(call.getArgument(0), Order.class); barrier.await(10, TimeUnit.SECONDS); return order; })
                .when(gated).findOne(any(Query.class), eq(Order.class));
        ReviewService service = service(gated);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> attempt(() -> service.create("alice", ORDER, "p", new CreateReviewRequest(5, null))));
            var b = executor.submit(() -> attempt(() -> service.create("alice", ORDER, "p", new CreateReviewRequest(1, null))));
            var results = List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
            assertThat(results.stream().filter(ReviewDTO.class::isInstance).count()).isEqualTo(1);
            assertThat(results.stream().filter(org.springframework.dao.DuplicateKeyException.class::isInstance).count()).isEqualTo(1);
        }
        assertThat(db.getCollection("reviews").countDocuments()).isEqualTo(1);
        assertThat(db.getCollection("reviews").find().first().getLong("version")).isZero();
    }

    @ParameterizedTest @ValueSource(strings = {"edit-edit", "edit-hide", "edit-delete", "hide-delete"})
    void sameVersionEditsModerationAndDeletionHaveOnlyOneWriter(String kind) throws Exception {
        String id = create(5).id(); var barrier = new CyclicBarrier(2); var reads = new AtomicInteger();
        MongoTemplate real = app.getBean(MongoTemplate.class), gated = mock(MongoTemplate.class, delegatesTo(real));
        doAnswer(call -> {
            var review = real.findOne(call.getArgument(0), Review.class);
            if (reads.incrementAndGet() <= 2) barrier.await(10, TimeUnit.SECONDS);
            return review;
        }).when(gated).findOne(any(Query.class), eq(Review.class));
        var service = service(gated); String[] actions = kind.split("-");
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> attempt(() -> mutate(service, actions[0], id)));
            var b = executor.submit(() -> attempt(() -> mutate(service, actions[1], id)));
            var results = List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
            assertThat(results.stream().filter(ResourceConflictException.class::isInstance).count()).isEqualTo(1);
            assertThat(results.stream().filter(v -> !(v instanceof RuntimeException)).count()).isEqualTo(1);
        }
        Document current = stored(id); assertThat(current.getLong("version")).isEqualTo(1L);
        if (current.getString("status").equals("HIDDEN")) {
            assertThat(current.getString("hideReason")).isEqualTo("Spam"); assertThat(current.getString("lastHiddenBy")).isEqualTo("admin");
        }
        if (current.get("deletedAt") != null) assertThat(current.getString("deletedBy")).isEqualTo("alice");
        assertThat(current.getString("userId")).isEqualTo("alice"); assertThat(current.getString("orderId")).isEqualTo(ORDER);
    }

    private ReviewDTO mutate(ReviewService service, String action, String id) {
        return switch (action) {
            case "edit" -> service.update("alice", id, new UpdateReviewRequest(4, "Edit", 0L));
            case "hide" -> service.hide("admin", id, new HideReviewRequest(0L, "Spam"));
            default -> { service.delete("alice", id, 0L); yield null; }
        };
    }
    private Object attempt(Callable<?> work) {
        try { Object result = work.call(); return result == null ? "deleted" : result; }
        catch (RuntimeException e) { return e; } catch (Exception e) { throw new IllegalStateException(e); }
    }
    private ReviewService service(MongoTemplate template) { return new ReviewService(template, Clock.fixed(FIXED_TIME, ZoneOffset.UTC), app.getBean(Validator.class), app.getBean(OrderTransactions.class)); }

    @Test void hiddenEditDoesNotUnhideAndRepeatedDeleteOrHideKeepsOriginalAudit() {
        var created = create(5); var hidden = reviews.hide("admin", created.id(), new HideReviewRequest(0L, " Spam "));
        var replay = reviews.hide("other-admin", created.id(), new HideReviewRequest(0L, "Other reason"));
        assertThat(replay).isEqualTo(hidden);
        var edited = reviews.update("alice", created.id(), new UpdateReviewRequest(4, "Fixed", 1L));
        assertThat(edited.status()).isEqualTo(ReviewStatus.HIDDEN); assertThat(edited.hideReason()).isEqualTo("Spam");
        assertThat(edited.lastHiddenAt()).isEqualTo(hidden.lastHiddenAt()); assertThat(edited.lastHiddenBy()).isEqualTo("admin");
        reviews.delete("alice", created.id(), 2L); Document deleted = stored(created.id());
        reviews.delete("alice", created.id(), 2L); assertThat(stored(created.id())).isEqualTo(deleted);
        assertThatThrownBy(() -> reviews.update("alice", created.id(), new UpdateReviewRequest(5, null, 3L))).isInstanceOf(ResourceConflictException.class);
        assertThatThrownBy(() -> reviews.hide("admin", created.id(), new HideReviewRequest(3L, "Spam"))).isInstanceOf(ResourceConflictException.class);
        assertThat(reviews.publicList("p", new ReviewSearchRequest()).totalElements()).isZero();
    }

    @Test void aggregationAndPagingOnlyIncludeVisibleNewReviewsAndBreakTimestampTiesById() {
        var fixed = service(app.getBean(MongoTemplate.class)); var ids = new ArrayList<String>();
        for (int rating : List.of(1, 2, 4, 5)) {
            String order = "cod_" + Integer.toString(rating).repeat(64); db.getCollection("orders").insertOne(order(order));
            var result = fixed.create("alice", order, "p", new CreateReviewRequest(rating, "rating " + rating));
            if (rating == 2) reviews.delete("alice", result.id(), 0L);
            else if (rating == 4) reviews.hide("admin", result.id(), new HideReviewRequest(0L, "Spam"));
            else ids.add(result.id());
        }
        db.getCollection("reviews").insertOne(new Document("_id", "legacy").append("productId", "p").append("rating", 5)
                .append("status", "OLD_STATUS").append("orderDetailId", "legacy-order-detail"));
        ids.sort(String::compareTo); var request = new ReviewSearchRequest(); request.setSize(1);
        var first = reviews.publicList("p", request); request.setPage(1); var second = reviews.publicList("p", request);
        assertThat(first.totalElements()).isEqualTo(2); assertThat(first.content().getFirst().id()).isEqualTo(ids.getFirst());
        assertThat(second.content().getFirst().id()).isEqualTo(ids.getLast());
        var summary = reviews.summary("p"); assertThat(summary.reviewCount()).isEqualTo(2);
        assertThat(summary.averageRating()).isEqualByComparingTo("3.00");
        assertThat(summary.ratingCounts()).hasSize(5).containsAllEntriesOf(Map.of(1, 1L, 2, 0L, 3, 0L, 4, 0L, 5, 1L));
        request.setPage(0); request.setRating(5); assertThat(reviews.publicList("p", request).totalElements()).isEqualTo(1);
        assertThat(reviews.mine("alice", new ReviewSearchRequest()).totalElements()).isEqualTo(4);
        var admin = new AdminReviewSearchRequest(); assertThat(reviews.adminList(admin).totalElements()).isEqualTo(4);
        admin.setIncludeDeleted(false); admin.setStatus(ReviewStatus.HIDDEN); assertThat(reviews.adminList(admin).totalElements()).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings = {"inactive", "deleted", "missing"})
    void historicalPurchaseStillAllowsReviewButHiddenCatalogDoesNotExposeIt(String kind) {
        if (kind.equals("missing")) db.getCollection("products").deleteOne(new Document("_id", "p"));
        else db.getCollection("products").updateOne(new Document("_id", "p"), new Document("$set",
                kind.equals("inactive") ? new Document("status", "INACTIVE") : new Document("deletedAt", new Date())));
        var created = create(5); assertThat(reviews.getMine("alice", created.id()).id()).isEqualTo(created.id());
        assertThatThrownBy(() -> reviews.publicList("p", new ReviewSearchRequest())).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> reviews.summary("p")).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test void zeroReviewsAreNotMisrepresentedAsZeroStarsAndSoldOutProductRemainsPublic() {
        db.getCollection("products").updateOne(new Document("_id", "p"), new Document("$set", new Document("status", "OUT_OF_STOCK").append("stockQuantity", 0)));
        var summary = reviews.summary("p"); assertThat(summary.reviewCount()).isZero(); assertThat(summary.averageRating()).isNull();
        assertThat(summary.ratingCounts().values()).containsOnly(0L);
        assertThat(reviews.publicList("p", new ReviewSearchRequest()).content()).isEmpty();
    }

    @Test void listingIndexesAreExplicitAndIdempotentWithoutMigratingLegacyReview() {
        db.getCollection("reviews").insertOne(new Document("_id", "legacy").append("orderDetailId", "old").append("status", "WHATEVER"));
        Document before = stored("legacy"); new DataSchema(db).apply(); new DataSchema(db).apply();
        assertThat(stored("legacy")).isEqualTo(before);
        assertThat(db.getCollection("reviews").listIndexes().into(new ArrayList<>()).stream().map(i -> i.getString("name")))
                .contains("_id_", "ix_reviews_public_created_v1", "ix_reviews_owner_created_v1", "ix_reviews_admin_created_v1");
    }

    @Test void actualHttpJwtOwnershipModerationAndPublicPrivacyWorkWithRealServices() throws Exception {
        String owner = token("alice", UserEnum.USER), other = token("bob", UserEnum.USER), admin = token("admin", UserEnum.ADMIN);
        var client = HttpClient.newHttpClient();
        assertThat(http(client, "POST", "/api/orders/" + ORDER + "/products/p/review", other, "{\"rating\":5}").statusCode()).isEqualTo(404);
        var create = http(client, "POST", "/api/orders/" + ORDER + "/products/p/review", owner,
                "{\"rating\":5,\"userId\":\"victim\",\"status\":\"HIDDEN\",\"orderDetailId\":\"forged\"}");
        assertThat(create.statusCode()).isEqualTo(201); String id = db.getCollection("reviews").find().first().getString("_id");
        assertThat(stored(id).getString("userId")).isEqualTo("alice"); assertThat(stored(id).getString("status")).isEqualTo("VISIBLE");
        var list = http(client, "GET", "/api/products/p/reviews", null, null); assertThat(list.statusCode()).isEqualTo(200);
        assertThat(list.body()).contains("\"verifiedPurchase\":true").doesNotContain("userId", "orderId", "hideReason", "version", "alice");
        assertThat(http(client, "GET", "/api/reviews/" + id, other, null).statusCode()).isEqualTo(404);
        assertThat(http(client, "GET", "/api/reviews/" + id, admin, null).statusCode()).isEqualTo(404);
        assertThat(http(client, "POST", "/api/admin/reviews/" + id + "/hide", owner, "{\"version\":0,\"reason\":\"Spam\"}").statusCode()).isEqualTo(403);
        assertThat(http(client, "POST", "/api/admin/reviews/" + id + "/hide", admin, "{\"version\":0,\"reason\":\"Spam\",\"actor\":\"forged\"}").statusCode()).isEqualTo(200);
        assertThat(stored(id).getString("lastHiddenBy")).isEqualTo("admin");
        assertThat(http(client, "GET", "/api/products/p/reviews/summary", null, null).body()).contains("\"reviewCount\":0", "\"averageRating\":null");
        assertThat(http(client, "GET", "/api/reviews/me", owner, null).body()).contains(id, "HIDDEN");
    }
    private String token(String id, UserEnum role) {
        User user = app.getBean(UserRepository.class).save(User.builder().id(id).email(id + "@example.com").role(role).status(UserStatus.ACTIVE).build());
        return app.getBean(JwtService.class).generateToken(user);
    }
    private HttpResponse<String> http(HttpClient client, String method, String path, String token, String body) throws Exception {
        int port = ((WebServerApplicationContext) app).getWebServer().getPort();
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(15));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (body != null) request.header("Content-Type", "application/json");
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
