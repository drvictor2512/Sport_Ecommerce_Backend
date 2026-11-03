package backend.service;

import backend.configure.ProductSearchProperties;
import backend.model.*;
import backend.exception.ChatUnavailableException;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.*;
import org.springframework.data.mongodb.core.query.Query;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ProductSemanticSearchTest {
    MongoTemplate mongo = mock(MongoTemplate.class);
    ProductEmbeddingService embeddings = mock(ProductEmbeddingService.class);
    ProductSearchProperties settings = new ProductSearchProperties();
    ProductChatCatalog catalog = new ProductChatCatalog(mongo, embeddings, settings);
    ProductChatAi.SearchIntent intent = new ProductChatAi.SearchIntent(true, "Comfortable shoes for long walks", "Nike|Other",
            List.of("running"), new BigDecimal("100000"), new BigDecimal("900000"));

    @BeforeEach
    void setup() { when(embeddings.embed(anyString())).thenReturn(Collections.nCopies(3072, 0.01)); }

    @SuppressWarnings("unchecked")
    void rank(List<Product> ids) {
        when(mongo.aggregate(any(TypedAggregation.class), eq(Product.class)))
                .thenReturn(new AggregationResults<>(ids, new Document()));
    }

    void assertBusinessFilters(Query query) {
        Document filter = query.getQueryObject();
        assertEquals(ProductStatus.ACTIVE, filter.get("status"));
        assertTrue(filter.containsKey("deletedAt")); assertNull(filter.get("deletedAt"));
        assertEquals(0, filter.get("stockQuantity", Document.class).get("$gt"));
        assertEquals(intent.minPrice(), filter.get("price", Document.class).get("$gte"));
        assertEquals(intent.maxPrice(), filter.get("price", Document.class).get("$lte"));
        assertEquals(List.of("running"), filter.get("subCategoryId", Document.class).get("$in"));
        Pattern brand = (Pattern) filter.get("brand");
        assertTrue(brand.matcher("nike|other").matches()); assertFalse(brand.matcher("Nike").matches());
    }

    @Test
    @SuppressWarnings("unchecked")
    void usesExistingIndexAndReturnsSemanticRankWithAllBusinessFilters() {
        Product first = Product.builder().id("p2").build(), second = Product.builder().id("p1").build();
        rank(List.of(first, second));
        when(mongo.find(any(Query.class), eq(Product.class))).thenReturn(List.of(second, first));
        assertEquals(List.of(first, second), catalog.search(intent));
        verify(embeddings).embed("Comfortable shoes for long walks");
        var pipeline = ArgumentCaptor.forClass(TypedAggregation.class);
        verify(mongo).aggregate(pipeline.capture(), eq(Product.class));
        Document vector = ((List<Document>) pipeline.getValue().toPipeline(Aggregation.DEFAULT_CONTEXT)).getFirst()
                .get("$vectorSearch", Document.class);
        assertEquals("product_vector_index", vector.get("index")); assertEquals("embedding", vector.get("path"));
        assertEquals(3072, ((List<?>) vector.get("queryVector")).size());
        assertEquals(100, vector.get("limit")); assertEquals(2000, vector.get("numCandidates"));
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(Product.class));
        assertBusinessFilters(query.getValue());
        assertFalse(query.getValue().getQueryObject().containsKey("$or"));
        assertEquals(List.of("p2", "p1"), query.getValue().getQueryObject().get("id", Document.class).get("$in"));
    }

    @Test
    void providerFailureReturnsServiceErrorWithoutReadingProducts() {
        when(embeddings.embed(anyString())).thenThrow(new IllegalStateException("Quota"));
        assertEquals(503, assertThrows(ChatUnavailableException.class, () -> catalog.search(intent)).getStatus());
        verifyNoInteractions(mongo);
    }

    @Test
    @SuppressWarnings("unchecked")
    void unavailableAtlasIndexReturnsServiceErrorWithoutAnotherSearch() {
        when(mongo.aggregate(any(TypedAggregation.class), eq(Product.class)))
                .thenThrow(new IllegalStateException("Index unavailable"));
        assertEquals(503, assertThrows(ChatUnavailableException.class, () -> catalog.search(intent)).getStatus());
        verify(mongo, never()).find(any(Query.class), eq(Product.class));
    }

    @Test
    void noEmbeddingsReturnsEmptyWithoutReadingUnrelatedProducts() {
        rank(List.of());
        assertTrue(catalog.search(intent).isEmpty());
        verify(mongo, never()).find(any(Query.class), eq(Product.class));
    }

    @Test
    void noEligibleSemanticCandidatesReturnsEmptyWithoutAnotherSearch() {
        rank(List.of(Product.builder().id("sold-out-or-inactive").build()));
        when(mongo.find(any(Query.class), eq(Product.class))).thenReturn(List.of());
        assertTrue(catalog.search(intent).isEmpty());
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo, times(1)).find(query.capture(), eq(Product.class));
        assertBusinessFilters(query.getValue());
    }

    @Test
    void finalIdRecheckOnlyRefreshesVectorResultIds() {
        when(mongo.find(any(Query.class), eq(Product.class))).thenReturn(List.of());
        catalog.findEligibleByIds(intent, List.of("p1"));
        verifyNoInteractions(embeddings);
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(Product.class));
        assertBusinessFilters(query.getValue()); assertFalse(query.getValue().getQueryObject().containsKey("$or"));
    }

    @Test
    void disabledSemanticSearchIsUnavailableWithoutAnotherSearch() {
        settings.setEnabled(false);
        assertEquals(503, assertThrows(ChatUnavailableException.class, () -> catalog.search(intent)).getStatus());
        verifyNoInteractions(embeddings);
        verifyNoInteractions(mongo);
    }
}
