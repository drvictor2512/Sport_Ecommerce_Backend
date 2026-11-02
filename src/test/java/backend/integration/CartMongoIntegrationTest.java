package backend.integration;

import backend.App;
import backend.dto.cart.*;
import backend.exception.ResourceConflictException;
import backend.exception.ResourceNotFoundException;
import backend.model.*;
import backend.repository.*;
import backend.service.*;
import backend.tools.DataSchema;
import com.mongodb.WriteConcern;
import com.mongodb.client.*;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.OptimisticLockingFailureException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real storage/CAS and JWT HTTP checks on the script's isolated loopback Mongo only. */
@EnabledIfSystemProperty(named = "mongo.it.uri", matches = "mongodb://127\\.0\\.0\\.1:\\d+")
class CartMongoIntegrationTest {
    MongoClient client;
    MongoDatabase database;
    String databaseName;
    final JsonMapper json = JsonMapper.builder().build();
    final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void setup() {
        databaseName = "sport_cart_it_" + UUID.randomUUID().toString().replace("-", "");
        client = MongoClients.create(System.getProperty("mongo.it.uri"));
        database = client.getDatabase(databaseName);
        database.getCollection("products").insertMany(List.of(product("p1"), product("p2")));
        new DataSchema(database).apply();
    }

    @AfterEach
    void cleanup() {
        if (client != null) {
            try {
                if (databaseName == null || !databaseName.matches("sport_cart_it_[0-9a-f]{32}"))
                    throw new IllegalStateException("Unsafe test database");
                client.getDatabase(databaseName).drop();
            } finally { client.close(); }
        }
    }

    @Test
    void allFiveRoutesEnforceOwnershipAndUseCurrentServerPricesWithoutReservingStock() throws Exception {
        try (var context = startApp()) {
            int port = ((WebServerApplicationContext) context).getWebServer().getPort();
            UserRepository users = context.getBean(UserRepository.class);
            User alice = users.save(User.builder().id("0123456789abcdef01234567").email("alice@example.com")
                    .role(UserEnum.USER).status(UserStatus.ACTIVE).build());
            User bob = users.save(User.builder().id("bob").email("bob@example.com").role(UserEnum.USER).status(UserStatus.ACTIVE).build());
            JwtService jwt = context.getBean(JwtService.class);
            String a = jwt.generateToken(alice), b = jwt.generateToken(bob);
            assertThat(request(port, "GET", "/api/cart", null, null).statusCode()).isEqualTo(401);
            assertThat(items(request(port, "GET", "/api/cart", a, null))).isEmpty();
            assertThat(database.getCollection("carts").countDocuments()).isZero();

            var added = request(port, "POST", "/api/cart/items", a,
                    "{\"productId\":\"p1\",\"quantity\":2,\"userId\":\"bob\",\"unitPrice\":0.01,\"total\":0.02}");
            assertThat(added.statusCode()).isEqualTo(200);
            assertThat(decimal(data(added).get("itemsTotal"))).isEqualByComparingTo("20.2468");
            Document stored = database.getCollection("carts").find(new Document("_id", alice.getId())).first();
            assertThat(stored).isNotNull();
            assertThat(stored.get("_id")).isInstanceOf(String.class); // Even a valid ObjectId hex string stays String.
            assertThat(stored.getList("items", Document.class)).singleElement().satisfies(item ->
                    assertThat(item.keySet()).containsExactlyInAnyOrder("productId", "quantity"));
            assertThat(stored).containsKeys("version", "createdAt", "updatedAt").doesNotContainKeys("price", "total", "userId");
            assertThat(items(request(port, "GET", "/api/cart?userId=" + alice.getId(), b, null))).isEmpty();
            assertThat(request(port, "PUT", "/api/cart/items/p1", b, "{\"quantity\":3}").statusCode()).isEqualTo(404);
            assertThat(request(port, "DELETE", "/api/cart/items/p1", b, null).statusCode()).isEqualTo(200);
            assertThat(request(port, "DELETE", "/api/cart", b, null).statusCode()).isEqualTo(200);
            assertThat(items(request(port, "GET", "/api/cart", a, null))).hasSize(1);

            assertThat(request(port, "POST", "/api/cart/items", a, "{\"productId\":\"p1\",\"quantity\":1}").statusCode()).isEqualTo(200);
            assertThat(items(request(port, "GET", "/api/cart", a, null)).getFirst().get("quantity")).isEqualTo(3);
            assertThat(request(port, "PUT", "/api/cart/items/p1", a, "{\"quantity\":4}").statusCode()).isEqualTo(200);
            assertThat(database.getCollection("products").find(new Document("_id", "p1")).first().getInteger("stockQuantity")).isEqualTo(100);

            database.getCollection("products").updateOne(new Document("_id", "p1"),
                    new Document("$set", new Document("price", new Decimal128(new BigDecimal("20.5"))).append("stockQuantity", 2)));
            var refreshed = request(port, "GET", "/api/cart", a, null);
            assertThat(data(refreshed).get("checkoutReady")).isEqualTo(false);
            assertThat(decimal(data(refreshed).get("itemsTotal"))).isEqualByComparingTo("82");
            assertThat(items(refreshed).getFirst().get("availability")).isEqualTo("INSUFFICIENT_STOCK");
            assertThat(request(port, "PUT", "/api/cart/items/p1", a, "{\"quantity\":5}").statusCode()).isEqualTo(409);
            // Reducing from 4 to 3 is allowed, even while stock is still below the desired quantity.
            assertThat(request(port, "PUT", "/api/cart/items/p1", a, "{\"quantity\":3}").statusCode()).isEqualTo(200);
            database.getCollection("products").updateOne(new Document("_id", "p1"),
                    new Document("$set", new Document("status", "INACTIVE")));
            var blocked = request(port, "GET", "/api/cart", a, null);
            assertThat(items(blocked)).hasSize(1);
            assertThat(items(blocked).getFirst().get("availability")).isEqualTo("UNAVAILABLE");
            assertThat(items(blocked).getFirst().get("productName")).isNull();
            assertThat(data(blocked).get("itemsTotal")).isNull();
            assertThat(request(port, "POST", "/api/cart/items", a, "{\"productId\":\"p1\",\"quantity\":1}").statusCode()).isEqualTo(404);
            assertThat(request(port, "DELETE", "/api/cart/items/p1", a, null).statusCode()).isEqualTo(200);
            assertThat(request(port, "DELETE", "/api/cart/items/p1", a, null).statusCode()).isEqualTo(200);
            assertThat(request(port, "POST", "/api/cart/items", a, "{\"productId\":\"p2\",\"quantity\":1}").statusCode()).isEqualTo(200);
            assertThat(request(port, "DELETE", "/api/cart", a, null).statusCode()).isEqualTo(200);
            var version = database.getCollection("carts").find(new Document("_id", alice.getId())).first().get("version");
            assertThat(request(port, "DELETE", "/api/cart", a, null).statusCode()).isEqualTo(200);
            assertThat(database.getCollection("carts").countDocuments()).isEqualTo(1);
            assertThat(database.getCollection("carts").find(new Document("_id", alice.getId())).first().get("version")).isEqualTo(version);
            assertThat(database.getCollection("orders").countDocuments()).isZero();
            assertThat(database.getCollection("coupons").countDocuments()).isZero();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"firstInsert", "sameItem", "differentItems"})
    void simultaneousAddsUseCasAndRetainBothSuccessfulChanges(String scenario) throws Exception {
        try (var context = startApp()) {
            var repository = context.getBean(CartRepository.class);
            var products = context.getBean(ProductRepository.class);
            var real = context.getBean(CartService.class);
            if (!scenario.equals("firstInsert")) real.addItem("race-user", new AddCartItemRequest("p1", 1));
            // Mock only the interface barrier, delegate actual reads/writes to the real Spring/Mongo repository.
            // Spying the AOP proxy itself interferes with SpringMockResolver during Mockito stubbing.
            CartRepository coordinated = mock(CartRepository.class, org.mockito.AdditionalAnswers.delegatesTo(repository));
            CyclicBarrier barrier = new CyclicBarrier(2);
            AtomicInteger firstReads = new AtomicInteger();
            doAnswer(call -> {
                var snapshot = repository.findById("race-user");
                if (firstReads.incrementAndGet() <= 2) barrier.await(10, TimeUnit.SECONDS);
                return snapshot;
            }).when(coordinated).findById("race-user");
            CartService service = new CartService(coordinated, products, Clock.systemUTC());
            try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
                Future<?> one = executor.submit(() -> service.addItem("race-user", new AddCartItemRequest("p1", 2)));
                Future<?> two = executor.submit(() -> service.addItem("race-user", new AddCartItemRequest(scenario.equals("differentItems") ? "p2" : "p1", 3)));
                one.get(20, TimeUnit.SECONDS);
                two.get(20, TimeUnit.SECONDS);
            }
            Cart finalCart = repository.findById("race-user").orElseThrow();
            assertThat(database.getCollection("carts").countDocuments()).isEqualTo(1);
            assertThat(finalCart.getItems()).extracting(CartItem::productId).doesNotHaveDuplicates();
            assertThat(finalCart.getItems().stream().mapToInt(CartItem::quantity).sum()).isEqualTo(scenario.equals("firstInsert") ? 5 : 6);
            assertThat(finalCart.getItems()).hasSize(scenario.equals("differentItems") ? 2 : 1);
            assertThat(database.getCollection("products").find(new Document("_id", "p1")).first().getInteger("stockQuantity")).isEqualTo(100);
        }
    }

    @Test
    void staleSnapshotsCannotOverwriteClearOrResurrectRemovedItems() {
        try (var context = startApp()) {
            var service = context.getBean(CartService.class);
            var repository = context.getBean(CartRepository.class);
            service.addItem("owner", new AddCartItemRequest("p1", 2));
            Cart stale = repository.findById("owner").orElseThrow();
            service.clearCart("owner");
            stale.setItems(List.of(new CartItem("p2", 1)));
            assertThatThrownBy(() -> repository.save(stale)).isInstanceOf(OptimisticLockingFailureException.class);
            assertThat(repository.findById("owner").orElseThrow().getItems()).isEmpty();
            service.addItem("owner", new AddCartItemRequest("p1", 1));
            assertThat(repository.findById("owner").orElseThrow().getVersion()).isGreaterThan(stale.getVersion());
        }
    }

    @Test
    void objectIdAliasesCannotCreateDuplicateLogicalItems() {
        ObjectId id = new ObjectId("abcdefabcdefabcdefabcdef");
        database.getCollection("products").insertOne(product(id).append("version", 0L));
        try (var context = startApp()) {
            var service = context.getBean(CartService.class);
            service.addItem("owner", new AddCartItemRequest(id.toHexString(), 1));
            assertThatThrownBy(() -> service.addItem("owner", new AddCartItemRequest(id.toHexString().toUpperCase(Locale.ROOT), 1)))
                    .isInstanceOf(backend.exception.ResourceNotFoundException.class);
            assertThat(service.getCart("owner").distinctItems()).isEqualTo(1);
        }
    }

    @Test
    void schemaRejectsUnacknowledgedWritesBeforeMigrationOrApiReadiness() {
        DataSchema unsafe = new DataSchema(database.withWriteConcern(WriteConcern.UNACKNOWLEDGED));
        assertThatThrownBy(unsafe::requireReady).isInstanceOf(IllegalStateException.class).hasMessageContaining("w=0");
        assertThatThrownBy(unsafe::apply).isInstanceOf(IllegalStateException.class).hasMessageContaining("w=0");
        assertThat(database.getCollection("products").countDocuments()).isEqualTo(2);
    }

    private Document product(Object id) {
        return new Document("_id", id).append("name", "Sports product").append("price", new Decimal128(new BigDecimal("10.1234")))
                .append("stockQuantity", 100).append("status", "ACTIVE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"putAfterAdd", "addAfterPut", "putAfterRemove", "putAfterClear", "deleteAfterAdd",
            "deleteAfterOtherAdd", "clearAfterAdd", "addAfterClear", "putAfterPut", "putAfterOtherRemove",
            "deleteAfterDelete", "clearAfterClear", "increaseAfterRetry"})
    void orderedMutationRacesRecomputeAgainstTheWinningCartWithoutResurrectingItems(String scenario) throws Exception {
        try (var context = startApp()) {
            CartRepository repository = context.getBean(CartRepository.class);
            CartService real = context.getBean(CartService.class);
            String owner = "mutation-race";
            real.addItem(owner, new AddCartItemRequest("p1", 4));
            real.addItem(owner, new AddCartItemRequest("p2", 1));
            long initialVersion = repository.findById(owner).orElseThrow().getVersion();
            CountDownLatch staleRead = new CountDownLatch(1), winnerDone = new CountDownLatch(1);
            AtomicInteger reads = new AtomicInteger();
            CartRepository delayed = mock(CartRepository.class, org.mockito.AdditionalAnswers.delegatesTo(repository));
            doAnswer(call -> {
                var snapshot = repository.findById(owner);
                if (reads.incrementAndGet() == 1) {
                    staleRead.countDown();
                    if (!winnerDone.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Winner did not complete");
                }
                return snapshot;
            }).when(delayed).findById(owner);
            CartService slow = new CartService(delayed, context.getBean(ProductRepository.class), Clock.systemUTC());
            try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
                Future<CartDTO> loser = executor.submit(() -> switch (scenario) {
                    case "addAfterPut", "addAfterClear" -> slow.addItem(owner, new AddCartItemRequest("p1", 3));
                    case "deleteAfterAdd", "deleteAfterOtherAdd", "deleteAfterDelete" -> slow.removeItem(owner, "p1");
                    case "clearAfterAdd", "clearAfterClear" -> slow.clearCart(owner);
                    case "increaseAfterRetry" -> slow.updateItem(owner, "p1", new UpdateCartItemRequest(3));
                    default -> slow.updateItem(owner, "p1", new UpdateCartItemRequest(6));
                });
                try {
                    assertThat(staleRead.await(10, TimeUnit.SECONDS)).isTrue();
                    switch (scenario) {
                        case "putAfterAdd", "deleteAfterAdd" -> real.addItem(owner, new AddCartItemRequest("p1", 3));
                        case "deleteAfterOtherAdd", "clearAfterAdd" -> real.addItem(owner, new AddCartItemRequest("p2", 3));
                        case "putAfterRemove", "deleteAfterDelete" -> real.removeItem(owner, "p1");
                        case "putAfterClear", "addAfterClear", "clearAfterClear" -> real.clearCart(owner);
                        case "putAfterOtherRemove" -> real.removeItem(owner, "p2");
                        default -> real.updateItem(owner, "p1", new UpdateCartItemRequest(2));
                    }
                    if (scenario.equals("increaseAfterRetry")) database.getCollection("products").updateOne(new Document("_id", "p1"),
                            new Document("$set", new Document("stockQuantity", 1)));
                } finally { winnerDone.countDown(); }
                if (scenario.equals("putAfterRemove") || scenario.equals("putAfterClear")) {
                    assertThatThrownBy(() -> loser.get(20, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
                            .hasCauseInstanceOf(ResourceNotFoundException.class);
                } else if (scenario.equals("increaseAfterRetry")) {
                    assertThatThrownBy(() -> loser.get(20, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
                            .hasCauseInstanceOf(ResourceConflictException.class);
                } else {
                    assertThat(loser.get(20, TimeUnit.SECONDS)).isNotNull();
                }
            }
            Map<String, Integer> expected = switch (scenario) {
                case "putAfterAdd", "putAfterPut" -> Map.of("p1", 6, "p2", 1);
                case "addAfterPut" -> Map.of("p1", 5, "p2", 1);
                case "putAfterRemove", "deleteAfterAdd", "deleteAfterDelete" -> Map.of("p2", 1);
                case "putAfterClear", "clearAfterAdd", "clearAfterClear" -> Map.of();
                case "deleteAfterOtherAdd" -> Map.of("p2", 4);
                case "addAfterClear" -> Map.of("p1", 3);
                case "putAfterOtherRemove" -> Map.of("p1", 6);
                case "increaseAfterRetry" -> Map.of("p1", 2, "p2", 1);
                default -> throw new IllegalArgumentException("Unknown scenario");
            };
            Cart finalCart = repository.findById(owner).orElseThrow();
            assertThat(quantities(finalCart)).isEqualTo(expected);
            boolean noSecondWrite = Set.of("putAfterRemove", "putAfterClear", "deleteAfterDelete", "clearAfterClear", "increaseAfterRetry").contains(scenario);
            assertThat(finalCart.getVersion()).isEqualTo(initialVersion + (noSecondWrite ? 1 : 2));
            assertThat(finalCart.getItems()).extracting(CartItem::productId).doesNotHaveDuplicates();
            assertThat(database.getCollection("carts").countDocuments()).isEqualTo(1);
        }
    }

    @Test
    void sixteenConcurrentAddsAccountForEverySuccessfulWriteAndAllowBoundedConflicts() throws Exception {
        try (var context = startApp()) {
            CartService service = context.getBean(CartService.class);
            CartRepository repository = context.getBean(CartRepository.class);
            service.addItem("load-owner", new AddCartItemRequest("p1", 1));
            long initialVersion = repository.findById("load-owner").orElseThrow().getVersion();
            CountDownLatch ready = new CountDownLatch(16), start = new CountDownLatch(1);
            int successes = 0;
            try (ExecutorService executor = Executors.newFixedThreadPool(16)) {
                List<Future<Boolean>> futures = new ArrayList<>();
                for (int i = 0; i < 16; i++) futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Missing load release");
                    try { service.addItem("load-owner", new AddCartItemRequest("p1", 1)); return true; }
                    catch (ResourceConflictException e) { return false; }
                }));
                try { assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue(); }
                finally { start.countDown(); }
                for (Future<Boolean> future : futures) if (future.get(20, TimeUnit.SECONDS)) successes++;
            }
            assertThat(successes).isBetween(1, 16); // 409 after bounded retries is an allowed outcome, not lost data.
            Cart cart = repository.findById("load-owner").orElseThrow();
            assertThat(quantities(cart)).isEqualTo(Map.of("p1", 1 + successes));
            assertThat(cart.getVersion()).isEqualTo(initialVersion + successes);
            assertThat(database.getCollection("carts").countDocuments()).isEqualTo(1);
            assertThat(database.getCollection("products").find(new Document("_id", "p1")).first().getInteger("stockQuantity")).isEqualTo(100);
        }
    }

    @Test
    void maximumCartUsesOneCatalogBatchAndExactMoneyAndLimitsRemainEnforced() {
        BigDecimal price = new BigDecimal("999999999999999.9999");
        List<Document> catalog = new ArrayList<>();
        List<CartItem> items = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            String id = "bulk-" + i;
            catalog.add(product(id).append("version", 0L).append("stockQuantity", 999).append("price", new Decimal128(price)));
            items.add(new CartItem(id, 999));
        }
        database.getCollection("products").insertMany(catalog);
        try (var context = startApp()) {
            CartRepository repository = context.getBean(CartRepository.class);
            ProductRepository productRepository = mock(ProductRepository.class,
                    org.mockito.AdditionalAnswers.delegatesTo(context.getBean(ProductRepository.class)));
            repository.save(Cart.builder().userId("max-owner").items(items).createdAt(Instant.now()).updatedAt(Instant.now()).build());
            CartService service = new CartService(repository, productRepository, Clock.systemUTC());
            long version = repository.findById("max-owner").orElseThrow().getVersion();
            CartDTO dto = service.getCart("max-owner");
            assertThat(dto.distinctItems()).isEqualTo(100);
            assertThat(dto.totalQuantity()).isEqualTo(99900);
            assertThat(dto.itemsTotal()).isEqualByComparingTo(price.multiply(BigDecimal.valueOf(99900)));
            assertThat(dto.checkoutReady()).isTrue();
            verify(productRepository, times(1)).findAllById(items.stream().map(CartItem::productId).toList());
            verify(productRepository, never()).findById(anyString());
            assertThat(repository.findById("max-owner").orElseThrow().getVersion()).isEqualTo(version);
            assertThatThrownBy(() -> service.addItem("max-owner", new AddCartItemRequest("p1", 1))).isInstanceOf(ResourceConflictException.class);
            assertThatThrownBy(() -> service.addItem("max-owner", new AddCartItemRequest("bulk-0", 1))).isInstanceOf(ResourceConflictException.class);
            assertThat(service.updateItem("max-owner", "bulk-0", new UpdateCartItemRequest(999)).totalQuantity()).isEqualTo(99900);
            assertThat(repository.findById("max-owner").orElseThrow().getVersion()).isEqualTo(version);
            service.removeItem("max-owner", "bulk-0");
            assertThat(service.addItem("max-owner", new AddCartItemRequest("p1", 100)).distinctItems()).isEqualTo(100);
        }
    }

    @Test
    void catalogTransitionsKeepMixedCartReferencesAndNeverSilentlyClampOrOmitItems() {
        try (var context = startApp()) {
            CartService service = context.getBean(CartService.class);
            CartRepository repository = context.getBean(CartRepository.class);
            service.addItem("catalog-owner", new AddCartItemRequest("p1", 4));
            service.addItem("catalog-owner", new AddCartItemRequest("p2", 2));
            long version = repository.findById("catalog-owner").orElseThrow().getVersion();
            var collection = database.getCollection("products");
            collection.updateOne(new Document("_id", "p1"), new Document("$set", new Document("price", new Decimal128(new BigDecimal("0.12345")))
                    .append("status", "OUT_OF_STOCK").append("stockQuantity", 10)));
            CartDTO dto = service.getCart("catalog-owner");
            assertThat(dto.items().getFirst().availability()).isEqualTo(CartItemAvailability.OUT_OF_STOCK);
            assertThat(dto.itemsTotal()).isEqualByComparingTo("20.74060"); // Exact legacy price, no rounding policy invented for checkout.
            assertThat(dto.checkoutReady()).isFalse();
            collection.updateOne(new Document("_id", "p1"), new Document("$set", new Document("status", "ACTIVE").append("stockQuantity", 0)));
            assertThat(service.getCart("catalog-owner").items().getFirst().availability()).isEqualTo(CartItemAvailability.OUT_OF_STOCK);
            collection.updateOne(new Document("_id", "p1"), new Document("$set", new Document("stockQuantity", 2)));
            assertThat(service.getCart("catalog-owner").items().getFirst().availability()).isEqualTo(CartItemAvailability.INSUFFICIENT_STOCK);
            for (Document change : List.of(new Document("status", "INACTIVE"), new Document("status", "ACTIVE").append("deletedAt", new Date()),
                    new Document("deletedAt", null).append("price", new Decimal128(BigDecimal.ZERO)))) {
                collection.updateOne(new Document("_id", "p1"), new Document("$set", change));
                assertMixedBlockedCart(service.getCart("catalog-owner"));
            }
            collection.deleteOne(new Document("_id", "p1"));
            assertMixedBlockedCart(service.getCart("catalog-owner"));
            assertThat(repository.findById("catalog-owner").orElseThrow().getVersion()).isEqualTo(version);
            assertThat(quantities(repository.findById("catalog-owner").orElseThrow())).isEqualTo(Map.of("p1", 4, "p2", 2));
            collection.insertOne(product("p1").append("version", 0L));
            assertThat(service.getCart("catalog-owner").checkoutReady()).isTrue();
            assertThat(repository.findById("catalog-owner").orElseThrow().getVersion()).isEqualTo(version);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "null"})
    void persistedCartWithoutUsableVersionFailsWithoutRepairOrOverwrite(String kind) {
        Document legacy = new Document("_id", "legacy-owner").append("items", List.of(new Document("productId", "p1").append("quantity", 2)));
        if (kind.equals("null")) legacy.append("version", null);
        database.getCollection("carts").insertOne(legacy);
        try (var context = startApp()) {
            CartService service = context.getBean(CartService.class);
            assertThatThrownBy(() -> service.getCart("legacy-owner")).isInstanceOf(ResourceConflictException.class);
            assertThatThrownBy(() -> service.clearCart("legacy-owner")).isInstanceOf(ResourceConflictException.class);
            assertThat(database.getCollection("carts").find(new Document("_id", "legacy-owner")).first()).isEqualTo(legacy);
        }
    }

    private Map<String, Integer> quantities(Cart cart) {
        Map<String, Integer> result = new LinkedHashMap<>();
        cart.getItems().forEach(item -> {
            if (result.put(item.productId(), item.quantity()) != null) throw new IllegalStateException("Duplicate item");
        });
        return result;
    }
    private void assertMixedBlockedCart(CartDTO cart) {
        assertThat(cart.items()).hasSize(2);
        assertThat(cart.totalQuantity()).isEqualTo(6);
        assertThat(cart.items().getFirst().availability()).isEqualTo(CartItemAvailability.UNAVAILABLE);
        assertThat(cart.items().getFirst().productName()).isNull();
        assertThat(cart.items().getFirst().unitPrice()).isNull();
        assertThat(cart.items().getLast().subtotal()).isEqualByComparingTo("20.2468");
        assertThat(cart.itemsTotal()).isNull();
        assertThat(cart.checkoutReady()).isFalse();
    }
    private ConfigurableApplicationContext startApp() {
        return new SpringApplicationBuilder(App.class).run(
                "--server.port=0", "--spring.mongodb.uri=" + System.getProperty("mongo.it.uri") + "/" + databaseName,
                "--app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256", "--app.jwt.expiration-ms=60000",
                "--app.jwt.refresh-expiration-ms=3600000", "--server.servlet.session.cookie.name=TEST_SESSION",
                "--app.cloudinary.cloud-name=test-cloud", "--app.cloudinary.api-key=test-key", "--app.cloudinary.api-secret=test-secret",
                "--app.resend.api-key=test-key", "--app.resend.from-email=test@example.com",
                "--logging.level.root=WARN", "--spring.main.banner-mode=off");
    }
    private HttpResponse<String> request(int port, String method, String path, String token, String body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(15));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (body != null) builder.header("Content-Type", "application/json");
        builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
    @SuppressWarnings("unchecked")
    private Map<String, Object> data(HttpResponse<String> response) {
        return (Map<String, Object>) json.readValue(response.body(), Map.class).get("data");
    }
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> items(HttpResponse<String> response) { return (List<Map<String, Object>>) data(response).get("items"); }
    private BigDecimal decimal(Object value) { return new BigDecimal(value.toString()); }
}
