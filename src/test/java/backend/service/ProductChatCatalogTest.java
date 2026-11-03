package backend.service;

import backend.model.ProductStatus;
import backend.configure.ProductSearchProperties;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductChatCatalogTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final ProductChatCatalog catalog = new ProductChatCatalog(mongo, mock(ProductEmbeddingService.class), new ProductSearchProperties());

    @Test
    void searchAlwaysConstrainsVisibilityStockBudgetAndBrand() {
        var plan = new ProductChatAi.SearchIntent(true, "Shoes for daily running", "Nike|Other", List.of("running"),
                new BigDecimal("100000"), new BigDecimal("900000"));
        var query = catalog.eligibleQuery(plan, List.of("p1"));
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
        assertFalse(filter.containsKey("$or"));
    }

    @Test
    void freshProductLookupRequiresExplicitVectorResultIds() {
        var intent = new ProductChatAi.SearchIntent(true, "Running shoes", null, null, null, null);
        assertTrue(catalog.findEligibleByIds(intent, null).isEmpty());
        assertTrue(catalog.findEligibleByIds(intent, List.of()).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> catalog.eligibleQuery(intent, null));
        verifyNoInteractions(mongo);
    }
}
