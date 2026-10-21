package backend.service;

import backend.model.Category;
import backend.model.Product;
import backend.model.ProductStatus;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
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

    public ProductChatCatalog(MongoTemplate mongo) { this.mongo = mongo; }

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

    public List<Product> search(ProductChatAi.SearchPlan plan, Collection<String> ids) {
        Query query = query(plan, ids);
        query.fields().include("name").include("brand").include("price").include("stockQuantity")
                .include("description").include("subCategoryId").include("imageUrls").include("status");
        return mongo.find(query, Product.class);
    }

    // AI supplies values only. It cannot supply Mongo operators, arbitrary regex, sort, or visibility rules.
    Query query(ProductChatAi.SearchPlan plan, Collection<String> ids) {
        Criteria visible = Criteria.where("status").is(ProductStatus.ACTIVE).and("deletedAt").is(null)
                .and("stockQuantity").gt(0);
        BigDecimal minimum = plan.minPrice() == null ? BigDecimal.ZERO : plan.minPrice();
        Criteria price = Criteria.where("price").gte(minimum);
        if (plan.maxPrice() != null) price.lte(plan.maxPrice());
        Query query = Query.query(visible).addCriteria(price);
        if (ids != null) query.addCriteria(Criteria.where("id").in(ids));
        if (plan.brand() != null && !plan.brand().isBlank())
            query.addCriteria(Criteria.where("brand").regex("^" + Pattern.quote(plan.brand().trim()) + "$", "i"));
        if (plan.subCategoryIds() != null && !plan.subCategoryIds().isEmpty())
            query.addCriteria(Criteria.where("subCategoryId").in(plan.subCategoryIds()));
        if (plan.keywords() != null && !plan.keywords().isEmpty()) {
            List<Criteria> terms = new ArrayList<>();
            for (String word : plan.keywords()) {
                String literal = Pattern.quote(word.trim());
                terms.add(Criteria.where("name").regex(literal, "i"));
                terms.add(Criteria.where("description").regex(literal, "i"));
            }
            query.addCriteria(new Criteria().orOperator(terms));
        }
        return query.with(Sort.by("price").ascending().and(Sort.by("id"))).limit(20)
                .maxTime(Duration.ofSeconds(3));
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
