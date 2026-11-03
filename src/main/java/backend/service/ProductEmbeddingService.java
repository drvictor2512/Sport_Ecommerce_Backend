package backend.service;

import backend.configure.ProductSearchProperties;
import backend.model.Category;
import backend.model.Product;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class ProductEmbeddingService {
    public static final int DIMENSIONS = 3072;
    public static final String MODEL = "gemini-embedding-001";
    private static final Logger log = LoggerFactory.getLogger(ProductEmbeddingService.class);
    private final MongoTemplate mongo;
    private final ObjectProvider<EmbeddingModel> models;
    private final ProductSearchProperties settings;
    private final AtomicBoolean batchRunning = new AtomicBoolean();

    public enum Status { UPDATED, SKIPPED, STALE, FAILED }
    public record Item(String productId, Status status) {}
    public record Batch(int page, int size, boolean hasMore, List<Item> items) {}

    public ProductEmbeddingService(MongoTemplate mongo,
            @Qualifier("productEmbeddingModel") ObjectProvider<EmbeddingModel> models, ProductSearchProperties settings) {
        this.mongo = mongo; this.models = models; this.settings = settings;
    }

    public List<Double> embed(String text) {
        EmbeddingModel model = requireModel();
        float[] values = model.embed(text);
        if (values == null || values.length != DIMENSIONS) throw new IllegalStateException("Embedding must have 3072 dimensions");
        List<Double> vector = new ArrayList<>(DIMENSIONS);
        for (float value : values) vector.add((double) value);
        if (!validVector(vector)) throw new IllegalStateException("Embedding contains invalid values or has zero norm");
        return List.copyOf(vector);
    }

    private EmbeddingModel requireModel() {
        if (!settings.isEnabled()) throw new IllegalStateException("Product vector search is disabled");
        EmbeddingModel model = models.getIfAvailable();
        if (model == null) throw new IllegalStateException("Gemini embedding is not configured");
        return model;
    }

    /** After product commit only. A provider failure never rolls back a valid product write. */
    public Status synchronizeSafely(Product product) {
        if (!settings.isEnabled()) return Status.SKIPPED;
        try {
            String content = content(product);
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest((MODEL + "\n" + content).getBytes(StandardCharsets.UTF_8)));
            if (validVector(product.getEmbedding())
                    && (product.getEmbeddingModel() == null || MODEL.equals(product.getEmbeddingModel()))
                    && (product.getEmbeddingContentHash() == null || hash.equals(product.getEmbeddingContentHash())))
                return Status.SKIPPED;

            // Invalidate stale vectors before contacting Gemini. Explicit version prevents MongoTemplate's
            // automatic @Version increment: metadata writes must not change business versions/timestamps.
            Query unchanged = unchanged(product);
            Update clear = new Update().unset("embedding").unset("embeddingContentHash").unset("embeddingModel")
                    .set("version", product.getVersion());
            if (mongo.updateFirst(unchanged, clear, Product.class).getMatchedCount() != 1) return Status.STALE;
            List<Double> vector = embed(content);
            Update update = new Update().set("embedding", vector).set("embeddingContentHash", hash)
                    .set("embeddingModel", MODEL).set("version", product.getVersion());
            if (mongo.updateFirst(unchanged(product), update, Product.class).getMatchedCount() != 1) return Status.STALE;
            product.setEmbedding(vector); product.setEmbeddingContentHash(hash); product.setEmbeddingModel(MODEL);
            return Status.UPDATED;
        } catch (Exception failure) {
            // Do not log provider bodies, product descriptions, API keys or Mongo connection strings.
            log.warn("Product embedding failed productId={} errorType={}", product.getId(), failure.getClass().getSimpleName());
            return Status.FAILED;
        }
    }

    private Query unchanged(Product p) {
        return Query.query(Criteria.where("id").is(p.getId()).and("version").is(p.getVersion())
                .and("deletedAt").is(null).and("name").is(p.getName()).and("description").is(p.getDescription())
                .and("brand").is(p.getBrand()).and("subCategoryId").is(p.getSubCategoryId()))
                .maxTime(Duration.ofSeconds(3));
    }

    String content(Product product) {
        String category = "", subCategory = "";
        if (product.getSubCategoryId() != null) {
            Query query = Query.query(Criteria.where("subCategories.id").is(product.getSubCategoryId()))
                    .maxTime(Duration.ofSeconds(3));
            query.fields().include("name").include("subCategories.id").include("subCategories.name");
            Category parent = mongo.findOne(query, Category.class);
            if (parent != null) {
                category = text(parent.getName(), 200);
                if (parent.getSubCategories() != null) subCategory = parent.getSubCategories().stream()
                        .filter(Objects::nonNull).filter(s -> product.getSubCategoryId().equals(s.getId()))
                        .map(s -> text(s.getName(), 200)).findFirst().orElse("");
            }
        }
        return "Product: " + text(product.getName(), 300) + "\nBrand: " + text(product.getBrand(), 200)
                + "\nCategory: " + category + " / " + subCategory
                + "\nDescription: " + text(product.getDescription(), 3000);
    }

    public Batch backfill(int page, int size) {
        if (page < 0 || page > 10000 || size < 1 || size > 10) throw new IllegalArgumentException("page 0-10000; size 1-10");
        requireModel();
        if (!batchRunning.compareAndSet(false, true)) throw new backend.exception.ResourceConflictException("Một batch embedding đang chạy; thử lại sau");
        try {
            Query query = Query.query(Criteria.where("deletedAt").is(null)).with(Sort.by("id"))
                    .skip((long) page * size).limit(size + 1).maxTime(Duration.ofSeconds(3));
            List<Product> products = mongo.find(query, Product.class);
            List<Item> items = new ArrayList<>();
            boolean delay = false;
            for (Product product : products.stream().limit(size).toList()) {
                if (delay) {
                    try { Thread.sleep(settings.getBatchDelayMs()); }
                    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IllegalStateException("Embedding batch interrupted"); }
                }
                Status status = synchronizeSafely(product);
                items.add(new Item(product.getId(), status));
                delay = status == Status.UPDATED || status == Status.FAILED;
            }
            return new Batch(page, size, products.size() > size, List.copyOf(items));
        } finally { batchRunning.set(false); }
    }

    public static boolean validVector(List<Double> vector) {
        return vector != null && vector.size() == DIMENSIONS
                && vector.stream().allMatch(v -> v != null && Double.isFinite(v))
                && vector.stream().anyMatch(v -> v != 0.0);
    }

    private static String text(String value, int max) {
        return value == null ? "" : value.substring(0, Math.min(value.length(), max)).trim();
    }
}
