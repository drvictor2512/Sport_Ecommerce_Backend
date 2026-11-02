package backend.integration;

import backend.App;
import backend.dto.category.CategoryRequest;
import backend.dto.product.ProductRequest;
import backend.exception.ResourceConflictException;
import backend.model.Category;
import backend.model.Product;
import backend.model.ProductStatus;
import backend.repository.CategoryRepository;
import backend.repository.ProductRepository;
import backend.service.*;
import backend.tools.DataSchema;
import com.mongodb.client.*;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.mongodb.core.*;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Actual service/session/version mapping and replica-set conflicts; only Cloudinary and gates are fake. */
@EnabledIfSystemProperty(named = "mongo.it.replica", matches = "true")
@EnabledIfSystemProperty(named = "mongo.it.uri", matches = "mongodb://127\\.0\\.0\\.1:\\d+")
class CatalogReferenceMongoIntegrationTest {
    private MongoClient client;
    private MongoDatabase db;
    private String name;
    private ConfigurableApplicationContext app;
    private ProductService products;
    private CategoryService categories;
    private MediaService media;

    @TestConfiguration
    static class FakeMedia {
        @Bean @Primary MediaService testMediaService() { return mock(MediaService.class); }
    }

    @BeforeEach
    void start() {
        name = "sport_catalog_ref_it_" + UUID.randomUUID().toString().replace("-", "");
        client = MongoClients.create(System.getProperty("mongo.it.uri"));
        db = client.getDatabase(name);
        db.getCollection("categories").insertMany(List.of(category("target"), category("other")));
        new DataSchema(db).apply();
        app = new SpringApplicationBuilder(App.class, FakeMedia.class).run("--server.port=0",
                "--spring.mongodb.uri=" + System.getProperty("mongo.it.uri") + "/" + name,
                "--app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256", "--app.jwt.expiration-ms=60000",
                "--app.jwt.refresh-expiration-ms=3600000", "--app.cloudinary.cloud-name=test-cloud", "--app.cloudinary.api-key=test-key",
                "--app.cloudinary.api-secret=test-secret", "--app.resend.api-key=test-key", "--app.resend.from-email=test@example.com",
                "--logging.level.root=WARN", "--spring.main.banner-mode=off");
        products = app.getBean(ProductService.class);
        categories = app.getBean(CategoryService.class);
        media = app.getBean("testMediaService", MediaService.class);
        lenient().when(media.uploadImages(anyList())).thenReturn(List.of(
                new CloudinaryService.UploadedImage("https://example.com/new.png", "WWWJAVA/managed/new")));
    }

    @AfterEach
    void close() {
        if (app != null) app.close();
        if (client != null) {
            try {
                if (name == null || !name.matches("sport_catalog_ref_it_[0-9a-f]{32}")) throw new IllegalStateException("Unsafe test DB");
                client.getDatabase("admin").runCommand(new Document("configureFailPoint", "failCommand").append("mode", "off"));
                db.drop();
            } finally { client.close(); }
        }
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> races() {
        return Stream.of("create", "move").flatMap(product -> Stream.of("category", "child", "replace")
                .flatMap(removal -> Stream.of(true, false).map(productSlow ->
                        org.junit.jupiter.params.provider.Arguments.of(product, removal, productSlow))));
    }

    @ParameterizedTest(name = "{0} vs {1}; productSlow={2}")
    @MethodSource("races")
    void incomingProductAndCategoryRemovalCannotBothCommit(String action, String removal, boolean productSlow) throws Exception {
        if (action.equals("move")) db.getCollection("products").insertOne(product("other-sub", false));
        var gate = new Gate();
        if (productSlow) {
            ReflectionTestUtils.setField(products, "referenceWrites", writer(real -> {
                MongoOperations gated = mock(MongoOperations.class, delegatesTo(real));
                doAnswer(call -> {
                    var found = real.find(call.getArgument(0), Category.class);
                    gate.pauseOnce(); // Snapshot is taken before the competing removal commits.
                    return found;
                }).when(gated).find(any(Query.class), eq(Category.class));
                return gated;
            }));
        } else {
            ProductRepository repository = app.getBean(ProductRepository.class);
            ProductRepository gated = mock(ProductRepository.class, delegatesTo(repository));
            doAnswer(call -> {
                boolean found = repository.existsBySubCategoryIdIn(call.getArgument(0));
                gate.pauseOnce(); // Service's preliminary check is deliberately stale.
                return found;
            }).when(gated).existsBySubCategoryIdIn(anyList());
            ReflectionTestUtils.setField(categories, "productRepository", gated);
        }
        try (var executor = Executors.newSingleThreadExecutor()) {
            var slow = executor.submit(() -> attempt(() -> {
                if (productSlow) writeProduct(action); else remove(removal);
            }));
            try {
                assertThat(gate.read.await(10, TimeUnit.SECONDS)).isTrue();
                if (productSlow) remove(removal); else writeProduct(action);
            } finally { gate.release.countDown(); }
            Object result = slow.get(20, TimeUnit.SECONDS);
            assertThat(result).isInstanceOf(productSlow ? IllegalArgumentException.class : OptimisticLockingFailureException.class);
        }
        if (productSlow) {
            assertThat(hasTargetChild()).isFalse();
            assertThat(db.getCollection("products").countDocuments(new Document("subCategoryId", "target-sub"))).isZero();
            assertThat(db.getCollection("products").countDocuments()).isEqualTo(action.equals("move") ? 1 : 0);
            if (action.equals("move")) assertThat(productDoc().getString("subCategoryId")).isEqualTo("other-sub");
            if (action.equals("create")) verify(media).queue(List.of("WWWJAVA/managed/new"), "PRODUCT_SAVE_FAILED");
        } else {
            assertThat(hasTargetChild()).isTrue();
            assertThat(db.getCollection("products").countDocuments(new Document("subCategoryId", "target-sub"))).isEqualTo(1);
            assertThat(targetDoc().getLong("version")).isEqualTo(1L);
            verify(media, never()).queue(anyList(), anyString());
        }
        if (action.equals("create")) verify(media, times(1)).uploadImages(anyList());
        else verifyNoInteractions(media);
    }

    @ParameterizedTest
    @ValueSource(strings = {"category", "child", "replace"})
    void deletedProductAlreadyProtectsReferenceWhileRestoreRuns(String removal) throws Exception {
        db.getCollection("products").insertOne(product("target-sub", true));
        var gate = new Gate();
        ReflectionTestUtils.setField(products, "referenceWrites", writer(real -> {
            MongoOperations gated = mock(MongoOperations.class, delegatesTo(real));
            doAnswer(call -> {
                var found = real.find(call.getArgument(0), Category.class);
                gate.pauseOnce();
                return found;
            }).when(gated).find(any(Query.class), eq(Category.class));
            return gated;
        }));
        try (var executor = Executors.newSingleThreadExecutor()) {
            var restore = executor.submit(() -> products.restoreProduct("p", "restorer"));
            try {
                assertThat(gate.read.await(10, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> remove(removal)).isInstanceOf(IllegalArgumentException.class);
            } finally { gate.release.countDown(); }
            assertThat(restore.get(20, TimeUnit.SECONDS).getStatus()).isEqualTo(ProductStatus.INACTIVE);
        }
        assertThat(hasTargetChild()).isTrue();
        assertThat(productDoc().get("deletedAt")).isNull();
        assertThat(productDoc().getString("lastDeletedBy")).isEqualTo("deleter");
        assertThat(productDoc().getString("lastRestoredBy")).isEqualTo("restorer");
        verifyNoInteractions(media);
    }

    @ParameterizedTest
    @ValueSource(strings = {"category", "child", "replace"})
    void transactionalGuardRollsBackCategoryWriteEvenWithoutServicePrecheck(String removal) {
        db.getCollection("products").insertOne(product("target-sub", true));
        Document before = targetDoc();
        Category target = app.getBean(CategoryRepository.class).findById("target").orElseThrow();
        var writes = app.getBean(CatalogReferenceWrites.class);
        assertThatThrownBy(() -> {
            if (removal.equals("category")) writes.deleteCategory(target);
            else {
                target.setName("Changed but must roll back");
                target.setSubCategories(List.of());
                writes.saveCategoryRemovingChildren(target, List.of("target-sub"));
            }
        }).isInstanceOf(IllegalArgumentException.class);
        assertThat(targetDoc()).isEqualTo(before);
        assertThat(db.getCollection("products").countDocuments()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"create", "update"})
    void productWriteFailureRollsBackSharedFenceAndQueuesOnlyUncommittedImages(String action) {
        if (action.equals("update")) db.getCollection("products").insertOne(product("target-sub", false));
        Document parentBefore = targetDoc(), productBefore = productDoc();
        ReflectionTestUtils.setField(products, "referenceWrites", writer(real -> {
            MongoOperations failed = mock(MongoOperations.class, delegatesTo(real));
            if (action.equals("create")) doThrow(new ResourceConflictException("Injected insert failure"))
                    .when(failed).insert(any(Product.class));
            else doThrow(new OptimisticLockingFailureException("Injected save failure"))
                    .when(failed).save(any(Product.class));
            return failed;
        }));
        assertThatThrownBy(() -> {
            if (action.equals("create")) products.createProduct(request(true), "admin");
            else products.updateProduct("p", request(true), "admin");
        }).isInstanceOfAny(ResourceConflictException.class, OptimisticLockingFailureException.class);
        assertThat(targetDoc()).isEqualTo(parentBefore);
        assertThat(productDoc()).isEqualTo(productBefore);
        verify(media).queue(List.of("WWWJAVA/managed/new"), "PRODUCT_SAVE_FAILED");
        verify(media, never()).queue(anyList(), eq("PRODUCT_IMAGES_REPLACED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"transient", "unknownCommit"})
    void driverRetryDoesNotRepeatUploadOrReuseAbortedProductVersion(String fault) {
        client.getDatabase("admin").runCommand(new Document("configureFailPoint", "failCommand")
                .append("mode", new Document("times", 1)).append("data", new Document("failCommands",
                        List.of(fault.equals("transient") ? "insert" : "commitTransaction"))
                        .append("errorCode", fault.equals("transient") ? 112 : 91)
                        .append("errorLabels", List.of(fault.equals("transient") ? "TransientTransactionError" : "UnknownTransactionCommitResult"))));
        var result = products.createProduct(request(true), "admin");
        assertThat(db.getCollection("products").countDocuments()).isEqualTo(1);
        Document stored = db.getCollection("products").find().first();
        assertThat(stored.getString("_id")).isEqualTo(result.getId());
        assertThat(stored.getLong("version")).isZero();
        assertThat(targetDoc().getLong("version")).isEqualTo(1L);
        verify(media, times(1)).uploadImages(anyList());
        verify(media, never()).queue(anyList(), anyString());
    }

    @Test
    void ambiguousLegacyChildIdsCannotCreateAnotherBrokenReference() {
        db.getCollection("categories").updateOne(new Document("_id", "other"),
                new Document("$set", new Document("subCategories", List.of(new Document("_id", "target-sub").append("name", "Duplicate")))));
        assertThatThrownBy(() -> products.createProduct(request(true), "admin")).isInstanceOf(ResourceConflictException.class);
        assertThat(db.getCollection("products").countDocuments()).isZero();
        assertThat(targetDoc().getLong("version")).isZero();
        verify(media).queue(List.of("WWWJAVA/managed/new"), "PRODUCT_SAVE_FAILED");
    }

    @Test
    void referenceFenceRejectsStaleCategorySaveWithoutChangingCategoryMetadataTimestamp() {
        Category old = app.getBean(CategoryRepository.class).findById("target").orElseThrow();
        Object timestamp = targetDoc().get("updatedAt");
        products.createProduct(request(true), "admin");
        old.setSubCategories(List.of());
        assertThatThrownBy(() -> app.getBean(CategoryRepository.class).save(old)).isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(hasTargetChild()).isTrue();
        assertThat(targetDoc().get("updatedAt")).isEqualTo(timestamp);
    }

    @Test
    void staleProductVersionRejectsUpdateWithoutAdvancingCategoryFence() {
        db.getCollection("products").insertOne(product("target-sub", false));
        Product old = app.getBean(ProductRepository.class).findById("p").orElseThrow();
        db.getCollection("products").updateOne(new Document("_id", "p"), new Document("$inc", new Document("version", 1L)));
        assertThatThrownBy(() -> app.getBean(CatalogReferenceWrites.class).saveProduct(old, false, "admin"))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(targetDoc().getLong("version")).isZero();
        assertThat(productDoc().getLong("version")).isEqualTo(1L);
    }

    private CatalogReferenceWrites writer(Function<MongoOperations, MongoOperations> decorate) {
        var result = new CatalogReferenceWrites(new OrderTransactions(app.getBean(MongoTemplate.class)) {
            @Override public <T> T execute(Function<MongoOperations, T> work) {
                return super.execute(real -> work.apply(decorate.apply(real)));
            }
        });
        return result;
    }

    private static class Gate {
        final CountDownLatch read = new CountDownLatch(1), release = new CountDownLatch(1);
        final AtomicBoolean first = new AtomicBoolean(true);
        void pauseOnce() throws InterruptedException {
            if (first.compareAndSet(true, false)) {
                read.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Competing write never finished");
            }
        }
    }

    private Object attempt(Runnable work) {
        try { work.run(); return "committed"; } catch (RuntimeException e) { return e; }
    }

    private void writeProduct(String action) {
        if (action.equals("create")) products.createProduct(request(true), "admin");
        else products.updateProduct("p", request(false), "admin");
    }

    private void remove(String removal) {
        switch (removal) {
            case "category" -> categories.deleteCategory("target");
            case "child" -> categories.deleteSubCategory("target", "target-sub");
            case "replace" -> categories.updateCategory("target", new CategoryRequest("Target", "Replacement", List.of()));
            default -> throw new IllegalArgumentException(removal);
        }
    }

    private ProductRequest request(boolean images) {
        var request = new ProductRequest();
        request.setSubCategoryId("target-sub"); request.setName("Racket"); request.setBrand("Test");
        request.setPrice(new BigDecimal("10000")); request.setStockQuantity(5); request.setStatus(ProductStatus.ACTIVE);
        if (images) request.setImages(List.of(new MockMultipartFile("images", "new.png", "image/png", new byte[]{1})));
        return request;
    }

    private Document category(String id) {
        return new Document("_id", id).append("name", id.equals("target") ? "Target" : "Other").append("nameKey", id)
                .append("version", 0L).append("updatedAt", Date.from(Instant.parse("2020-01-01T00:00:00Z")))
                .append("subCategories", List.of(new Document("_id", id + "-sub").append("name", id + " child")));
    }

    private Document product(String sub, boolean deleted) {
        var result = new Document("_id", "p").append("name", "Old racket").append("subCategoryId", sub)
                .append("price", new Decimal128(new BigDecimal("10000"))).append("stockQuantity", 5).append("status", "ACTIVE")
                .append("version", 0L).append("imageUrls", List.of("https://example.com/old.png"))
                .append("imagePublicIds", List.of("WWWJAVA/managed/old"));
        if (deleted) result.append("deletedAt", Date.from(Instant.parse("2020-01-01T00:00:00Z")))
                .append("lastDeletedAt", Date.from(Instant.parse("2020-01-01T00:00:00Z"))).append("lastDeletedBy", "deleter");
        return result;
    }

    private Document targetDoc() { return db.getCollection("categories").find(new Document("_id", "target")).first(); }
    private Document productDoc() { return db.getCollection("products").find(new Document("_id", "p")).first(); }
    private boolean hasTargetChild() {
        Document parent = targetDoc();
        return parent != null && parent.getList("subCategories", Document.class).stream()
                .anyMatch(child -> "target-sub".equals(child.getString("_id")));
    }
}
