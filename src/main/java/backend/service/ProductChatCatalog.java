package backend.service;

import backend.model.Category;
import backend.model.Product;
import backend.model.ProductStatus;
import backend.exception.ChatUnavailableException;
import backend.configure.ProductSearchProperties;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.*;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;

@Component
public class ProductChatCatalog {
    public record CategoryOption(String category, String subCategoryId, String subCategory) {}
    public record Candidate(String id, String name, String brand, BigDecimal price, int stockQuantity,
                            String category, String subCategory, String description) {}

    private final MongoTemplate mongo;
    private final ProductEmbeddingService embeddings;
    private final ProductSearchProperties settings;
    private static final Logger log = LoggerFactory.getLogger(ProductChatCatalog.class);

    public ProductChatCatalog(MongoTemplate mongo, ProductEmbeddingService embeddings, ProductSearchProperties settings) {
        this.mongo = mongo; this.embeddings = embeddings; this.settings = settings;
    }

    public List<CategoryOption> categories() {
        Query query = new Query().limit(100).with(Sort.by("id")).maxTime(Duration.ofSeconds(3));
        query.fields().include("name").include("subCategories");
        return mongo.find(query, Category.class).stream()
                .flatMap(c -> (c.getSubCategories() == null ? List.<backend.model.SubCategory>of()
                        : c.getSubCategories()).stream().filter(Objects::nonNull)
                        .filter(s -> s.getId() != null)
                        .map(s -> new CategoryOption(clip(c.getName(), 100), s.getId(), clip(s.getName(), 100))))
                .limit(300).toList();
    }

    /** Only searches semantically. Provider/index failures are service errors, never a different search mode. */
    public List<Product> search(ProductChatAi.SearchIntent intent) {
        if (!settings.isEnabled()) throw new ChatUnavailableException(503);
        try {
            if (intent.semanticQuery() == null || intent.semanticQuery().isBlank())
                throw new IllegalArgumentException("A semantic query is required");
            List<Double> vector = embeddings.embed(intent.semanticQuery());
            var pipeline = Aggregation.newAggregation(Product.class,
                    context -> new Document("$vectorSearch", new Document("index", settings.getIndexName())
                            .append("path", "embedding").append("queryVector", vector)
                            .append("numCandidates", 2000).append("limit", 100)),
                    Aggregation.project("id"))
                    .withOptions(AggregationOptions.builder().maxTime(Duration.ofSeconds(3)).build());
            List<String> rankedIds = mongo.aggregate(pipeline, Product.class).getMappedResults().stream()
                    .map(Product::getId).filter(Objects::nonNull).distinct().toList();
            if (rankedIds.isEmpty()) return List.of();
            // Business filters run against fresh documents. The existing vector-only index is unchanged.
            Map<String, Product> current = new HashMap<>();
            findEligibleByIds(intent, rankedIds).forEach(p -> current.put(p.getId(), p));
            List<Product> result = rankedIds.stream().map(current::get).filter(Objects::nonNull).limit(20).toList();
            log.debug("Product search mode=vector returned={}", result.size());
            return result;
        } catch (RuntimeException failure) {
            log.warn("Product vector search unavailable errorType={}", failure.getClass().getSimpleName());
            throw new ChatUnavailableException(503);
        }
    }

    /** Refresh only the supplied vector-result IDs, including the final check after Gemini answers. */
    public List<Product> findEligibleByIds(ProductChatAi.SearchIntent intent, Collection<String> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        if (ids.size() > 100 || ids.stream().anyMatch(id -> id == null || id.isBlank()))
            throw new IllegalArgumentException("Invalid vector result IDs");
        Query query = eligibleQuery(intent, ids).limit(100).maxTime(Duration.ofSeconds(3));
        project(query);
        return mongo.find(query, Product.class);
    }

    private void project(Query query) {
        query.fields().include("name").include("brand").include("price").include("stockQuantity")
                .include("description").include("subCategoryId").include("imageUrls").include("status");
    }

    // Intent contains filter values only, never Mongo operators or arbitrary regular expressions.
    Query eligibleQuery(ProductChatAi.SearchIntent intent, Collection<String> ids) {
        if (ids == null || ids.isEmpty()) throw new IllegalArgumentException("Vector result IDs are required");
        Criteria visible = Criteria.where("status").is(ProductStatus.ACTIVE).and("deletedAt").is(null)
                .and("stockQuantity").gt(0);
        BigDecimal minimum = intent.minPrice() == null ? BigDecimal.ZERO : intent.minPrice();
        Criteria price = Criteria.where("price").gte(minimum);
        if (intent.maxPrice() != null) price.lte(intent.maxPrice());
        Query query = Query.query(visible).addCriteria(price);
        query.addCriteria(Criteria.where("id").in(ids));
        if (intent.brand() != null && !intent.brand().isBlank())
            query.addCriteria(Criteria.where("brand").regex("^" + Pattern.quote(intent.brand().trim()) + "$", "i"));
        if (intent.subCategoryIds() != null && !intent.subCategoryIds().isEmpty())
            query.addCriteria(Criteria.where("subCategoryId").in(intent.subCategoryIds()));
        return query;
    }

    public List<Candidate> context(List<Product> products, List<CategoryOption> categories) {
        Map<String, CategoryOption> names = new HashMap<>();
        categories.forEach(c -> names.put(c.subCategoryId(), c));
        return products.stream().map(p -> {
            CategoryOption c = names.get(p.getSubCategoryId());
            return new Candidate(p.getId(), clip(p.getName(), 200), clip(p.getBrand(), 100), p.getPrice(),
                    p.getStockQuantity(), c == null ? null : c.category(), c == null ? null : c.subCategory(),
                    clip(p.getDescription(), 1200));
        }).toList();
    }

    private static String clip(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max);
    }
}
