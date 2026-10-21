package backend.service;

import backend.model.ProductStatus;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class ProductChatCatalogTest {
    private final ProductChatCatalog catalog = new ProductChatCatalog(mock(MongoTemplate.class));

    @Test
    void searchAlwaysConstrainsVisibilityStockBudgetAndBrand() {
        var plan = new ProductChatAi.SearchPlan(true, List.of(".*"), "Nike|Other", List.of("running"),
                new BigDecimal("100000"), new BigDecimal("900000"));
        var query = catalog.query(plan, List.of("p1"));
        Document filter = query.getQueryObject();
        assertEquals(ProductStatus.ACTIVE, filter.get("status"));
        assertTrue(filter.containsKey("deletedAt"));
        assertNull(filter.get("deletedAt"));
        assertEquals(0, ((Document) filter.get("stockQuantity")).get("$gt"));
        assertEquals(plan.minPrice(), ((Document) filter.get("price")).get("$gte"));
        assertEquals(plan.maxPrice(), ((Document) filter.get("price")).get("$lte"));
        Pattern brand = (Pattern) filter.get("brand");
        assertTrue(brand.matcher("Nike|Other").matches());
        assertFalse(brand.matcher("Nike").matches());
        assertEquals(List.of("running"), ((Document) filter.get("subCategoryId")).get("$in"));
        assertEquals(List.of("p1"), ((Document) filter.get("id")).get("$in"));
        assertEquals(20, query.getLimit());
    }

    @Test
    void unfilteredBrowsingStillHasVisibilityStockAndBoundedResults() {
        var query = catalog.query(new ProductChatAi.SearchPlan(true, null, null, null, null, null), null);
        assertEquals(ProductStatus.ACTIVE, query.getQueryObject().get("status"));
        assertEquals(BigDecimal.ZERO, ((Document) query.getQueryObject().get("price")).get("$gte"));
        assertEquals(20, query.getLimit());
        assertEquals(new Document("price", 1).append("id", 1), query.getSortObject());
    }
}
