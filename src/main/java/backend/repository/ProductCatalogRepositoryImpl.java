package backend.repository;

import backend.model.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Duration;
import java.util.regex.Pattern;

public class ProductCatalogRepositoryImpl implements ProductCatalogRepository {
    private final MongoTemplate mongo;

    public ProductCatalogRepositoryImpl(MongoTemplate mongo) { this.mongo = mongo; }

    @Override
    public Page<Product> findProducts(ProductSearchFilter filter, Pageable pageable) {
        Query query = new Query().maxTime(Duration.ofSeconds(3));
        if (!filter.includeDeleted()) query.addCriteria(Criteria.where("deletedAt").is(null));
        if (filter.statuses() != null) query.addCriteria(Criteria.where("status").in(filter.statuses()));
        if (filter.subCategoryIds() != null) query.addCriteria(Criteria.where("subCategoryId").in(filter.subCategoryIds()));
        if (filter.name() != null) query.addCriteria(Criteria.where("name").regex(Pattern.quote(filter.name()), "i"));
        if (filter.brand() != null) query.addCriteria(Criteria.where("brand").regex("^" + Pattern.quote(filter.brand()) + "$", "i"));
        if (filter.minPrice() != null || filter.maxPrice() != null) {
            Criteria price = Criteria.where("price");
            if (filter.minPrice() != null) price.gte(filter.minPrice());
            if (filter.maxPrice() != null) price.lte(filter.maxPrice());
            query.addCriteria(price);
        }
        // Count has the exact same predicates, but never skip/limit/sort from the page query.
        long total = mongo.count(query, Product.class);
        var content = mongo.find(Query.of(query).with(pageable), Product.class);
        return new PageImpl<>(content, pageable, total);
    }
}
