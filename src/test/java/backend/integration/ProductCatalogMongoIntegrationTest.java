package backend.integration;

import backend.App;
import backend.model.User;
import backend.model.UserEnum;
import backend.model.UserStatus;
import backend.repository.UserRepository;
import backend.repository.ProductRepository;
import backend.service.ProductService;
import backend.model.ProductStatus;
import backend.service.JwtService;
import backend.tools.DataSchema;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.bson.types.Decimal128;

import static org.assertj.core.api.Assertions.assertThat;

/** Real HTTP/security/Spring Data queries, using only the script's isolated loopback Mongo. */
@EnabledIfSystemProperty(named = "mongo.it.uri", matches = "mongodb://127\\.0\\.0\\.1:\\d+")
@EnabledIfSystemProperty(named = "mongo.it.replica", matches = "true")
class ProductCatalogMongoIntegrationTest {
    private MongoClient client;
    private MongoDatabase database;
    private String databaseName;
    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper json = JsonMapper.builder().build();

    @BeforeEach
    void setup() {
        databaseName = "sport_b1_it_" + UUID.randomUUID().toString().replace("-", "");
        client = MongoClients.create(System.getProperty("mongo.it.uri"));
        database = client.getDatabase(databaseName);
        database.getCollection("categories").insertMany(List.of(
                new Document("_id", "category").append("name", "Sports").append("subCategories", List.of(
                        new Document("_id", "sub").append("name", "Tennis"),
                        new Document("_id", "sub-two").append("name", "Badminton"))),
                new Document("_id", "empty-category").append("name", "Empty").append("subCategories", List.of()),
                new Document("_id", "other-category").append("name", "Other").append("subCategories", List.of(
                        new Document("_id", "other-sub").append("name", "Other")))));
        Date deletedAt = Date.from(Instant.parse("2026-10-04T00:00:00Z"));
        database.getCollection("products").insertMany(List.of(
                product("active", "ACTIVE", "sub", "Racket active", 5).append("deletedAt", null),
                product("sold-out", "OUT_OF_STOCK", "sub", "Racket sold out", 0),
                product("legacy-zero-stock", "ACTIVE", "sub", "Racket legacy", 0),
                product("literal", "ACTIVE", "sub-two", "Racket.* [PRO]", 2),
                product("other", "ACTIVE", "other-sub", "Other product", 1),
                product("inactive", "INACTIVE", "sub", "Racket inactive", 5),
                product("deleted", "ACTIVE", "sub", "Racket deleted", 5).append("deletedAt", deletedAt),
                product("deleted-sold-out", "OUT_OF_STOCK", "sub", "Racket deleted", 0).append("deletedAt", deletedAt),
                product("null-status", null, "sub", "Racket null", 5),
                product("missing-status", null, "sub", "Racket missing", 5)));
        database.getCollection("products").updateOne(new Document("_id", "missing-status"),
                new Document("$unset", new Document("status", "")));
        new DataSchema(database).apply();
    }

    @AfterEach
    void cleanup() {
        if (client != null) {
            try {
                if (databaseName == null || !databaseName.matches("sport_b1_it_[0-9a-f]{32}"))
                    throw new IllegalStateException("Unsafe test database name");
                client.getDatabase(databaseName).drop();
            } finally { client.close(); }
        }
    }

    @Test
    void everyPublicReadEnforcesVisibilityAndOnlyCurrentAdminsCanReadManagementData() throws Exception {
        // SpringApplicationBuilder does not invoke App.main or load the user's .env.
        try (var context = startApp()) {
            int port = ((WebServerApplicationContext) context).getWebServer().getPort();
            UserRepository users = context.getBean(UserRepository.class);
            User admin = users.save(User.builder().id("catalog-admin").email("admin@example.com").role(UserEnum.ADMIN).status(UserStatus.ACTIVE).build());
            User customer = users.save(User.builder().id("catalog-customer").email("customer@example.com").role(UserEnum.USER).status(UserStatus.ACTIVE).build());
            JwtService jwt = context.getBean(JwtService.class);
            String adminToken = jwt.generateToken(admin), userToken = jwt.generateToken(customer);

            assertIds(port, "/api/products", "active", "sold-out", "legacy-zero-stock", "literal", "other");
            assertIds(port, "/api/products?status=INACTIVE&includeDeleted=true", "active", "sold-out", "legacy-zero-stock", "literal", "other");
            assertIds(port, "/api/products/search?name=rAcKeT", "active", "sold-out", "legacy-zero-stock", "literal");
            assertIds(port, "/api/products/search?name=Racket.*", "literal");
            assertIds(port, "/api/products/search?name=%5BPRO%5D", "literal");
            assertIds(port, "/api/products/category/category", "active", "sold-out", "legacy-zero-stock", "literal");
            assertIds(port, "/api/products/subcategory/sub", "active", "sold-out", "legacy-zero-stock");
            assertIds(port, "/api/products/category/empty-category");
            assertIds(port, "/api/products/search?name=not-present");
            assertIds(port, "/api/products/search?name=inactive");
            assertIds(port, "/api/products/search?name=deleted");
            for (String id : List.of("active", "sold-out", "legacy-zero-stock", "literal", "other")) {
                var response = get(port, "/api/products/" + id, null);
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(data(response)).isInstanceOf(Map.class);
                assertThat(((Map<?, ?>) data(response)).containsKey("deletedAt")).isFalse();
            }
            for (String id : List.of("inactive", "deleted", "deleted-sold-out", "null-status", "missing-status", "missing")) {
                for (String token : new String[]{null, userToken, adminToken}) {
                    var response = get(port, "/api/products/" + id, token);
                    assertThat(response.statusCode()).isEqualTo(404);
                    assertThat(response.body()).contains("Không tìm thấy sản phẩm").doesNotContain("imagePublicIds", "deletedAt");
                }
            }
            for (String path : List.of("/api/products/category/missing", "/api/products/subcategory/missing"))
                assertThat(get(port, path, null).statusCode()).isEqualTo(404);

            for (String path : List.of("/api/admin/products", "/api/admin/products/inactive")) {
                assertThat(get(port, path, null).statusCode()).isEqualTo(401);
                assertThat(get(port, path, userToken).statusCode()).isEqualTo(403);
                assertThat(get(port, path, adminToken).statusCode()).isEqualTo(200);
            }
            assertThat((List<?>) ((Map<?, ?>) data(get(port, "/api/admin/products", adminToken))).get("content")).hasSize(10);
            var deletedResponse = get(port, "/api/admin/products/deleted", adminToken);
            assertThat(deletedResponse.statusCode()).isEqualTo(200);
            assertThat(((Map<?, ?>) data(deletedResponse)).get("deletedAt")).isNotNull();
            assertThat(deletedResponse.body()).doesNotContain("imagePublicIds", "version");
            assertThat(get(port, "/api/admin/products/missing", adminToken).statusCode()).isEqualTo(404);
            // Real current DB role, not the ADMIN claim from the already-issued JWT.
            var changed = database.getCollection("users").updateOne(new Document("_id", admin.getId()),
                    new Document("$set", new Document("role", "USER")));
            assertThat(changed.getMatchedCount()).isEqualTo(1);
            assertThat(get(port, "/api/admin/products", adminToken).statusCode()).isEqualTo(403);
            // GETs never mutate/delete catalog or create media cleanup tasks.
            assertThat(database.getCollection("products").countDocuments()).isEqualTo(10);
            assertThat(database.getCollection("media_cleanup_tasks").countDocuments()).isZero();
        }
    }

    @Test
    void pagingCombinedFiltersNumericPriceAndStableTieBreakingWorkThroughRealHttp() throws Exception {
        try (var context = startApp()) {
            int port = ((WebServerApplicationContext) context).getWebServer().getPort();
            User admin = context.getBean(UserRepository.class).save(User.builder().id("paging-admin")
                    .email("paging@example.com").role(UserEnum.ADMIN).status(UserStatus.ACTIVE).build());
            String token = context.getBean(JwtService.class).generateToken(admin);
            assertOrderedIds(port, "/api/products?sortBy=price&direction=asc&size=2", "sold-out", "legacy-zero-stock");
            assertOrderedIds(port, "/api/products?sortBy=price&direction=asc&size=2&page=1", "active", "literal");
            assertOrderedIds(port, "/api/products?sortBy=price&direction=asc&size=2&page=2", "other");
            assertOrderedIds(port, "/api/products?sortBy=price&direction=desc&size=2", "other", "literal");
            assertOrderedIds(port, "/api/products?sortBy=stockQuantity&direction=asc&size=2", "legacy-zero-stock", "sold-out");
            assertThat((Map<?, ?>) data(get(port, "/api/products?size=2&page=1", null)))
                    .satisfies(page -> {
                        assertThat(page.get("totalElements")).isEqualTo(5);
                        assertThat(page.get("totalPages")).isEqualTo(3);
                        assertThat(page.get("first")).isEqualTo(false);
                        assertThat(page.get("last")).isEqualTo(false);
                    });
            var beyond = (Map<?, ?>) data(get(port, "/api/products?size=2&page=3", null));
            assertThat((List<?>) beyond.get("content")).isEmpty();
            assertThat(beyond.get("totalElements")).isEqualTo(5);
            assertThat(beyond.get("totalPages")).isEqualTo(3);
            assertThat(beyond.get("last")).isEqualTo(true);

            assertIds(port, "/api/products?name=racket&brand=yonex&categoryId=category&minPrice=50&maxPrice=100", "active", "sold-out");
            assertIds(port, "/api/products?categoryId=category&subCategoryId=sub-two", "literal");
            assertIds(port, "/api/products?minPrice=75&maxPrice=75", "legacy-zero-stock");
            assertIds(port, "/api/products?minPrice=50&maxPrice=50", "sold-out");
            assertIds(port, "/api/products?brand=Yonex.*", "literal");
            assertIds(port, "/api/products?brand=Yonex", "active", "sold-out");
            assertIds(port, "/api/products?name=.*", "literal");
            assertIds(port, "/api/products?name=does-not-exist");
            var empty = (Map<?, ?>) data(get(port, "/api/products?categoryId=empty-category&size=3&page=2", null));
            assertThat((List<?>) empty.get("content")).isEmpty();
            assertThat(empty.get("page")).isEqualTo(2);
            assertThat(empty.get("size")).isEqualTo(3);
            assertThat(empty.get("totalElements")).isEqualTo(0);
            assertThat(get(port, "/api/products?categoryId=category&subCategoryId=other-sub", null).statusCode()).isEqualTo(400);
            assertThat(get(port, "/api/products/category/category?categoryId=other-category", null).statusCode()).isEqualTo(400);
            assertThat(get(port, "/api/products/subcategory/sub?subCategoryId=sub-two", null).statusCode()).isEqualTo(400);
            assertThat(get(port, "/api/products?categoryId=missing", null).statusCode()).isEqualTo(404);
            assertThat(get(port, "/api/products?subCategoryId=missing", null).statusCode()).isEqualTo(404);
            for (String query : List.of("page=-1", "size=101", "sortBy=password", "direction=sideways", "minPrice=200&maxPrice=50"))
                assertThat(get(port, "/api/products?" + query, null).statusCode()).isEqualTo(400);

            var inactive = (Map<?, ?>) data(get(port, "/api/admin/products?status=INACTIVE&includeDeleted=false", token));
            assertThat(inactive.get("totalElements")).isEqualTo(1);
            assertThat((List<?>) inactive.get("content")).hasSize(1);
            var all = (Map<?, ?>) data(get(port, "/api/admin/products?size=3&page=1", token));
            assertThat(all.get("totalElements")).isEqualTo(10);
            assertThat((List<?>) all.get("content")).hasSize(3);
            assertThat(((Map<?, ?>) data(get(port, "/api/admin/products?includeDeleted=false", token))).get("totalElements")).isEqualTo(8);
            assertThat(database.getCollection("products").find(new Document("_id", "active")).first().get("price"))
                    .isInstanceOf(Decimal128.class);
            // Real Spring writes, not only migrated raw fixtures, must use numeric BSON too.
            var repo = context.getBean(backend.repository.ProductRepository.class);
            var saved = repo.save(backend.model.Product.builder().id("new-price").name("New product")
                    .price(new BigDecimal("9.99")).status(backend.model.ProductStatus.ACTIVE).build());
            assertThat(saved.getPrice()).isEqualByComparingTo("9.99");
            assertThat(database.getCollection("products").find(new Document("_id", "new-price")).first().get("price"))
                    .isInstanceOf(Decimal128.class);
            assertOrderedIds(port, "/api/products?sortBy=price&direction=asc&size=1", "new-price");
        }
    }

    @Test
    void priceAuditIsReadOnlyAndApplyIsExactAndIdempotent() {
        database.getCollection("products").updateOne(new Document("_id", "active"),
                new Document("$set", new Document("price", "123.4567")));
        var schema = new DataSchema(database);
        assertThat(schema.audit().safe()).isTrue();
        assertThat(schema.audit().updatesRequired()).isEqualTo(1);
        assertThat(database.getCollection("products").find(new Document("_id", "active")).first().get("price")).isEqualTo("123.4567");
        schema.apply(); schema.apply();
        assertThat(schema.audit().updatesRequired()).isZero();
        assertThat(database.getCollection("products").find(new Document("_id", "active")).first().get("price"))
                .isEqualTo(new Decimal128(new BigDecimal("123.4567")));
        assertThat(database.getCollection("products").countDocuments()).isEqualTo(10);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-a-price", "-1", "0", "1e7000", "NaN"})
    void invalidPricesBlockMigrationBeforeAnyWrites(String invalid) {
        database.getCollection("products").updateOne(new Document("_id", "active"), new Document("$set", new Document("price", invalid)));
        var schema = new DataSchema(database);
        assertThat(schema.audit().issues()).contains("Invalid product price products: active");
        org.assertj.core.api.Assertions.assertThatThrownBy(schema::apply).isInstanceOf(IllegalStateException.class);
        assertThat(database.getCollection("products").find(new Document("_id", "active")).first().get("price")).isEqualTo(invalid);
        assertThat(database.getCollection("products").countDocuments()).isEqualTo(10);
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

    @Test
    void softDeleteRestoreAndExplicitRepublishPreserveImagesAndAuditThroughRealHttp() throws Exception {
        var imageUrls = List.of("https://example.com/retained.png");
        var publicIds = List.of("WWWJAVA/managed/retained");
        database.getCollection("products").updateOne(new Document("_id", "active"),
                new Document("$set", new Document("imageUrls", imageUrls).append("imagePublicIds", publicIds)
                        .append("createdAt", Date.from(Instant.parse("2026-10-01T00:00:00Z")))));
        try (var context = startApp()) {
            int port = ((WebServerApplicationContext) context).getWebServer().getPort();
            String deletingToken = token(context, "delete-admin", UserEnum.ADMIN);
            String restoringToken = token(context, "restore-admin", UserEnum.ADMIN);
            String customerToken = token(context, "customer", UserEnum.USER);
            for (String path : List.of("/api/products/active", "/api/admin/products/active", "/api/admin/products/active/restore")) {
                String method = path.endsWith("/restore") ? "POST" : "DELETE";
                assertThat(send(port, method, path, null, null, null).statusCode()).isEqualTo(401);
                assertThat(send(port, method, path, customerToken, null, null).statusCode()).isEqualTo(403);
            }
            assertThat(send(port, "POST", "/api/admin/products/active/restore", restoringToken, null, null).statusCode()).isEqualTo(409);
            assertThat(send(port, "DELETE", "/api/products/active?actorId=forged", deletingToken, null, null).statusCode()).isEqualTo(200);
            Document deleted = rawProduct("active");
            assertThat(deleted.get("deletedAt")).isInstanceOf(Date.class).isEqualTo(deleted.get("lastDeletedAt"));
            assertThat(deleted.getString("lastDeletedBy")).isEqualTo("delete-admin");
            assertThat(deleted.getLong("version")).isEqualTo(1L);
            assertThat(deleted.get("imageUrls")).isEqualTo(imageUrls);
            assertThat(deleted.get("imagePublicIds")).isEqualTo(publicIds);
            assertThat(deleted.getDate("createdAt")).isEqualTo(Date.from(Instant.parse("2026-10-01T00:00:00Z")));
            assertThat(send(port, "DELETE", "/api/admin/products/active", restoringToken, null, null).statusCode()).isEqualTo(200);
            assertThat(rawProduct("active")).isEqualTo(deleted);
            for (String path : List.of("/api/products", "/api/products/search?name=Racket", "/api/products/category/category", "/api/products/subcategory/sub")) {
                var page = (Map<?, ?>) data(get(port, path, deletingToken));
                var rows = (List<?>) page.get("content");
                assertThat(rows.stream().map(row -> (String) ((Map<?, ?>) row).get("id")).toList()).doesNotContain("active");
            }
            assertThat(get(port, "/api/products/active", deletingToken).statusCode()).isEqualTo(404);
            assertThat(((Map<?, ?>) data(get(port, "/api/admin/products?includeDeleted=false", deletingToken))).get("totalElements")).isEqualTo(7);
            assertThat(((Map<?, ?>) data(get(port, "/api/admin/products/active", deletingToken))).get("lifecycleAudit")).isInstanceOf(Map.class);
            var restore = send(port, "POST", "/api/admin/products/active/restore?status=ACTIVE&actorId=forged", restoringToken, null, null);
            assertThat(restore.statusCode()).isEqualTo(200);
            assertThat(((Map<?, ?>) data(restore)).get("status")).isEqualTo("INACTIVE");
            Document restored = rawProduct("active");
            assertThat(restored.get("deletedAt")).isNull();
            assertThat(restored.getString("lastRestoredBy")).isEqualTo("restore-admin");
            assertThat(restored.getDate("lastDeletedAt")).isEqualTo(deleted.getDate("lastDeletedAt"));
            assertThat(restored.getString("lastDeletedBy")).isEqualTo("delete-admin");
            assertThat(restored.get("lastRestoredAt")).isInstanceOf(Date.class);
            assertThat(restored.getLong("version")).isEqualTo(2L);
            assertThat(restored.get("imagePublicIds")).isEqualTo(publicIds);
            assertThat(get(port, "/api/products/active", null).statusCode()).isEqualTo(404);
            assertThat(send(port, "POST", "/api/admin/products/active/restore", restoringToken, null, null).statusCode()).isEqualTo(409);
            assertThat(rawProduct("active")).isEqualTo(restored);
            var published = updateProduct(port, "active", restoringToken, "sub", "ACTIVE");
            assertThat(published.statusCode()).isEqualTo(200);
            assertThat(get(port, "/api/products/active", null).statusCode()).isEqualTo(200);
            assertThat(get(port, "/api/products/active", deletingToken).body()).doesNotContain("lifecycleAudit", "lastDeletedBy", "lastRestoredBy", "imagePublicIds");
            assertThat(rawProduct("active").getString("lastDeletedBy")).isEqualTo("delete-admin");
            assertThat(rawProduct("active").get("imagePublicIds")).isEqualTo(publicIds);
            assertThat(send(port, "DELETE", "/api/admin/products/active", deletingToken, null, null).statusCode()).isEqualTo(200);
            assertThat(updateProduct(port, "active", restoringToken, "sub", "ACTIVE").statusCode()).isEqualTo(409);
            assertThat(rawProduct("active").getLong("version")).isEqualTo(4L);
            assertThat(database.getCollection("products").countDocuments()).isEqualTo(10);
            assertThat(database.getCollection("media_cleanup_tasks").countDocuments()).isZero();
        }
    }

    @Test
    void deletedReferencesBlockCategoryRemovalUntilRestoredAndMoved() throws Exception {
        try (var context = startApp()) {
            int port = ((WebServerApplicationContext) context).getWebServer().getPort();
            String admin = token(context, "admin", UserEnum.ADMIN);
            assertThat(send(port, "DELETE", "/api/admin/products/other", admin, null, null).statusCode()).isEqualTo(200);
            for (String path : List.of("/api/categories/other-category", "/api/categories/other-category/subcategories/other-sub")) {
                var blocked = send(port, "DELETE", path, admin, null, null);
                assertThat(blocked.statusCode()).isEqualTo(400);
                assertThat(blocked.body()).contains("kể cả sản phẩm đã xóa mềm");
            }
            assertThat(send(port, "PUT", "/api/categories/other-category", admin, "application/json",
                    "{\"name\":\"Other\",\"subCategories\":[]}").statusCode()).isEqualTo(400);
            assertThat(database.getCollection("categories").find(new Document("_id", "other-category")).first()).isNotNull();
            assertThat(send(port, "POST", "/api/admin/products/other/restore", admin, null, null).statusCode()).isEqualTo(200);
            assertThat(updateProduct(port, "other", admin, "sub", "INACTIVE").statusCode()).isEqualTo(200);
            assertThat(send(port, "DELETE", "/api/categories/other-category", admin, null, null).statusCode()).isEqualTo(200);
            assertThat(rawProduct("other").getString("subCategoryId")).isEqualTo("sub");
            assertThat(database.getCollection("products").countDocuments()).isEqualTo(10);
            assertThat(database.getCollection("media_cleanup_tasks").countDocuments()).isZero();
        }
    }

    @Test
    void staleProductSnapshotsCannotUndoDeleteOrRestoreInRealMongo() {
        try (var context = startApp()) {
            ProductRepository products = context.getBean(ProductRepository.class);
            ProductService service = context.getBean(ProductService.class);
            var staleUpdate = products.findById("active").orElseThrow();
            service.deleteProduct("active", "deleter");
            staleUpdate.setName("stale update");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> products.save(staleUpdate))
                    .isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
            var staleDeletion = products.findById("active").orElseThrow();
            service.restoreProduct("active", "restorer");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> products.save(staleDeletion))
                    .isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
            var current = products.findById("active").orElseThrow();
            assertThat(current.getDeletedAt()).isNull();
            assertThat(current.getName()).isEqualTo("Racket active");
            assertThat(current.getStatus()).isEqualTo(ProductStatus.INACTIVE);
            assertThat(current.getVersion()).isEqualTo(2L);
            assertThat(current.getLastDeletedBy()).isEqualTo("deleter");
            assertThat(current.getLastRestoredBy()).isEqualTo("restorer");
            assertThat(database.getCollection("media_cleanup_tasks").countDocuments()).isZero();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"delete", "restore"})
    void concurrentLifecycleWritersWithSameSnapshotHaveOnlyOneWinner(String operation) throws Exception {
        try (var context = startApp()) {
            ProductRepository realProducts = context.getBean(ProductRepository.class);
            if (operation.equals("restore")) context.getBean(ProductService.class).deleteProduct("active", "initial-deleter");
            var bridge = org.mockito.Mockito.mock(ProductRepository.class, org.mockito.AdditionalAnswers.delegatesTo(realProducts));
            var sameSnapshot = new java.util.concurrent.CyclicBarrier(2);
            org.mockito.Mockito.doAnswer(invocation -> {
                var snapshot = realProducts.findById("active");
                sameSnapshot.await(5, java.util.concurrent.TimeUnit.SECONDS);
                return snapshot;
            }).when(bridge).findById("active");
            // Only synchronize the two reads; all writes still use Spring Data and native Mongo.
            ProductService racingService = new ProductService();
            org.springframework.test.util.ReflectionTestUtils.setField(racingService, "productRepository", bridge);
            org.springframework.test.util.ReflectionTestUtils.setField(racingService, "categoryRepository", context.getBean(backend.repository.CategoryRepository.class));
            org.springframework.test.util.ReflectionTestUtils.setField(racingService, "mediaService", context.getBean(backend.service.MediaService.class));
            org.springframework.test.util.ReflectionTestUtils.setField(racingService, "referenceWrites", context.getBean(backend.service.CatalogReferenceWrites.class));
            org.springframework.test.util.ReflectionTestUtils.setField(racingService, "adminWrites", context.getBean(backend.service.AdminWrites.class));
            try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
                var first = executor.submit(() -> lifecycleResult(racingService, operation, "first-admin"));
                var second = executor.submit(() -> lifecycleResult(racingService, operation, "second-admin"));
                var results = List.of(first.get(10, java.util.concurrent.TimeUnit.SECONDS), second.get(10, java.util.concurrent.TimeUnit.SECONDS));
                assertThat(results.stream().filter("conflict"::equals).count()).isEqualTo(1);
                String winner = results.stream().filter(result -> !result.equals("conflict")).findFirst().orElseThrow();
                var current = realProducts.findById("active").orElseThrow();
                if (operation.equals("delete")) {
                    assertThat(current.getDeletedAt()).isNotNull();
                    assertThat(current.getLastDeletedBy()).isEqualTo(winner);
                    assertThat(current.getVersion()).isEqualTo(1L);
                } else {
                    assertThat(current.getDeletedAt()).isNull();
                    assertThat(current.getLastDeletedBy()).isEqualTo("initial-deleter");
                    assertThat(current.getLastRestoredBy()).isEqualTo(winner);
                    assertThat(current.getStatus()).isEqualTo(ProductStatus.INACTIVE);
                    assertThat(current.getVersion()).isEqualTo(2L);
                }
            }
            assertThat(database.getCollection("products").countDocuments()).isEqualTo(10);
            assertThat(database.getCollection("media_cleanup_tasks").countDocuments()).isZero();
        }
    }

    private String lifecycleResult(ProductService service, String operation, String actor) {
        try {
            if (operation.equals("delete")) service.deleteProduct("active", actor);
            else service.restoreProduct("active", actor);
            return actor;
        } catch (org.springframework.dao.OptimisticLockingFailureException e) {
            return "conflict";
        }
    }

    @Test
    void pendingCleanupCannotDestroyAnImageReferencedOnlyBySoftDeletedProduct() {
        String publicId = "WWWJAVA/managed/" + UUID.randomUUID();
        database.getCollection("products").updateOne(new Document("_id", "active"),
                new Document("$set", new Document("imagePublicIds", List.of(publicId))));
        try (var context = startApp()) {
            context.getBean(ProductService.class).deleteProduct("active", "admin");
            var provider = org.mockito.Mockito.mock(backend.service.CloudinaryService.class);
            var cleanup = new backend.service.MediaCleanupService(context.getBean(backend.repository.MediaCleanupRepository.class),
                    context.getBean(org.springframework.data.mongodb.core.MongoTemplate.class), provider, true);
            cleanup.queue(List.of(publicId), "OLDER_PENDING_TASK");
            String taskId = cleanup.pending().stream().filter(task -> task.getPublicId().equals(publicId))
                    .findFirst().orElseThrow().getId();
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> cleanup.execute(taskId))
                    .isInstanceOf(backend.exception.ResourceConflictException.class).hasMessageContaining("vẫn đang được sử dụng");
            org.mockito.Mockito.verifyNoInteractions(provider);
            assertThat(context.getBean(backend.repository.MediaCleanupRepository.class).findById(taskId).orElseThrow().isCompleted()).isFalse();
            assertThat(rawProduct("active").get("imagePublicIds")).isEqualTo(List.of(publicId));
        }
    }

    @Test
    void legacyDeletedProductsRestoreWithoutInventedDeletionAuditAndBrokenReferencesRemainDeleted() throws Exception {
        try (var context = startApp()) {
            int port = ((WebServerApplicationContext) context).getWebServer().getPort();
            String admin = token(context, "admin", UserEnum.ADMIN);
            var restored = send(port, "POST", "/api/admin/products/deleted/restore", admin, null, null);
            assertThat(restored.statusCode()).isEqualTo(200);
            assertThat(rawProduct("deleted").getDate("lastDeletedAt")).isEqualTo(Date.from(Instant.parse("2026-10-04T00:00:00Z")));
            assertThat(rawProduct("deleted").get("lastDeletedBy")).isNull();
            assertThat(rawProduct("deleted").getString("lastRestoredBy")).isEqualTo("admin");
            database.getCollection("products").updateOne(new Document("_id", "deleted-sold-out"),
                    new Document("$set", new Document("subCategoryId", "no-longer-exists")));
            Document before = rawProduct("deleted-sold-out");
            assertThat(send(port, "POST", "/api/admin/products/deleted-sold-out/restore", admin, null, null).statusCode()).isEqualTo(409);
            assertThat(rawProduct("deleted-sold-out")).isEqualTo(before);
        }
    }

    private String token(ConfigurableApplicationContext context, String id, UserEnum role) {
        User user = context.getBean(UserRepository.class).save(User.builder().id(id).email(id + "@example.com")
                .role(role).status(UserStatus.ACTIVE).build());
        return context.getBean(JwtService.class).generateToken(user);
    }

    private Document rawProduct(String id) {
        return database.getCollection("products").find(new Document("_id", id)).first();
    }

    private HttpResponse<String> send(int port, String method, String path, String token, String contentType, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(10));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (contentType != null) request.header("Content-Type", contentType);
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> updateProduct(int port, String id, String token, String subId, String status) throws Exception {
        String boundary = "test" + UUID.randomUUID().toString().replace("-", "");
        var fields = Map.of("subCategoryId", subId, "name", " Republished racket ", "brand", " Yonex ",
                "price", "100", "stockQuantity", "5", "status", status, "lastDeletedBy", "forged", "deletedAt", "2000-01-01T00:00:00");
        StringBuilder body = new StringBuilder();
        fields.forEach((key, value) -> body.append("--").append(boundary).append("\r\nContent-Disposition: form-data; name=\"")
                .append(key).append("\"\r\n\r\n").append(value).append("\r\n"));
        body.append("--").append(boundary).append("--\r\n");
        return send(port, "PUT", "/api/products/" + id, token, "multipart/form-data; boundary=" + boundary, body.toString());
    }

    private void assertOrderedIds(int port, String path, String... ids) throws Exception {
        var response = get(port, path, null);
        assertThat(response.statusCode()).as(path).isEqualTo(200);
        List<?> items = (List<?>) ((Map<?, ?>) data(response)).get("content");
        assertThat(items.stream().map(item -> (String) ((Map<?, ?>) item).get("id")).toList()).containsExactly(ids);
    }

    private Document product(String id, String status, String subCategory, String name, int stock) {
        return new Document("_id", id).append("status", status).append("subCategoryId", subCategory)
                .append("name", name).append("stockQuantity", stock).append("version", 0L)
                .append("price", switch (id) { case "sold-out" -> "50.00"; case "legacy-zero-stock" -> 75;
                    case "literal" -> "200.00"; case "other" -> "500.00"; default -> "100.00"; })
                .append("brand", switch (id) { case "legacy-zero-stock" -> "Wilson"; case "literal" -> "Yonex.*";
                    case "other" -> "Nike"; default -> "Yonex"; });
    }

    private HttpResponse<String> get(int port, String path, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(10));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return http.send(builder.GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private Object data(HttpResponse<String> response) throws Exception {
        return json.readValue(response.body(), Map.class).get("data");
    }

    private void assertIds(int port, String path, String... ids) throws Exception {
        var response = get(port, path, null);
        assertThat(response.statusCode()).as(path).isEqualTo(200);
        List<?> items = (List<?>) ((Map<?, ?>) data(response)).get("content");
        assertThat(items.stream().map(item -> (String) ((Map<?, ?>) item).get("id")).toList()).containsExactlyInAnyOrder(ids);
    }
}
