package backend.service;

import backend.configure.ProductSearchProperties;
import backend.model.*;
import com.mongodb.client.result.UpdateResult;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ProductEmbeddingServiceTest {
    MongoTemplate mongo = mock(MongoTemplate.class);
    EmbeddingModel model = mock(EmbeddingModel.class);
    @SuppressWarnings("unchecked") ObjectProvider<EmbeddingModel> provider = mock(ObjectProvider.class);
    ProductSearchProperties settings = new ProductSearchProperties();
    ProductEmbeddingService service = new ProductEmbeddingService(mongo, provider, settings);
    Product product;

    @BeforeEach
    void setup() {
        product = Product.builder().id("legacy-product").version(7L).name("Ball").description("Outdoor training")
                .brand("Brand").subCategoryId("sub").price(BigDecimal.TEN).stockQuantity(2).build();
        when(provider.getIfAvailable()).thenReturn(model);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(Product.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));
    }

    static float[] vector() { float[] values = new float[3072]; Arrays.fill(values, 0.01f); return values; }

    @Test
    void stores3072DimensionsInExistingProductWithoutChangingItsBusinessFieldsOrVersion() {
        when(model.embed(anyString())).thenReturn(vector());
        assertEquals(ProductEmbeddingService.Status.UPDATED, service.synchronizeSafely(product));
        var updates = ArgumentCaptor.forClass(Update.class);
        var queries = ArgumentCaptor.forClass(Query.class);
        verify(mongo, times(2)).updateFirst(queries.capture(), updates.capture(), eq(Product.class));
        var fields = updates.getAllValues().getLast().getUpdateObject().get("$set", org.bson.Document.class);
        assertEquals(Set.of("embedding", "embeddingContentHash", "embeddingModel", "version"), fields.keySet());
        assertEquals(3072, ((List<?>) fields.get("embedding")).size());
        assertEquals(7L, fields.get("version"));
        assertEquals("legacy-product", queries.getValue().getQueryObject().get("id"));
        assertEquals(7L, queries.getValue().getQueryObject().get("version"));
        assertEquals("Ball", queries.getValue().getQueryObject().get("name"));
        assertEquals(BigDecimal.TEN, product.getPrice());
        verify(mongo, never()).save(any(Product.class));
    }

    @Test
    void invalidDimensionsAndQuotaErrorsNeverPersistAVector() {
        for (float[] invalid : List.of(new float[10], new float[3072])) {
            when(model.embed(anyString())).thenReturn(invalid);
            assertEquals(ProductEmbeddingService.Status.FAILED, service.synchronizeSafely(product));
        }
        when(model.embed(anyString())).thenThrow(new IllegalStateException("Quota"));
        assertEquals(ProductEmbeddingService.Status.FAILED, service.synchronizeSafely(product));
        var updates = ArgumentCaptor.forClass(Update.class);
        verify(mongo, times(3)).updateFirst(any(Query.class), updates.capture(), eq(Product.class));
        assertTrue(updates.getAllValues().stream().noneMatch(u -> u.getUpdateObject().get("$set", org.bson.Document.class).containsKey("embedding")));
        assertEquals("Ball", product.getName());
    }

    @Test
    void rejectsNanAndInfinityVectors() {
        float[] values = vector(); values[2] = Float.NaN;
        when(model.embed(anyString())).thenReturn(values);
        assertThrows(IllegalStateException.class, () -> service.embed("query"));
        values[2] = Float.POSITIVE_INFINITY;
        assertThrows(IllegalStateException.class, () -> service.embed("query"));
    }

    @Test
    void validExistingEmbeddingIsSkippedOnRerunWithoutCallingGemini() {
        product.setEmbedding(Collections.nCopies(3072, 0.01));
        assertEquals(ProductEmbeddingService.Status.SKIPPED, service.synchronizeSafely(product));
        verifyNoInteractions(model);
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(Product.class));
    }

    @Test
    void staleConcurrentProductIsNotEmbeddedOrOverwritten() {
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(Product.class)))
                .thenReturn(UpdateResult.acknowledged(0, 0L, null));
        assertEquals(ProductEmbeddingService.Status.STALE, service.synchronizeSafely(product));
        verifyNoInteractions(model);
    }

    @Test
    void embeddingTextContainsCategoryAndBrandButNotPriceStockOrImages() {
        Category parent = Category.builder().name("Football").subCategories(List.of(SubCategory.builder().id("sub").name("Balls").build())).build();
        when(mongo.findOne(any(Query.class), eq(Category.class))).thenReturn(parent);
        String text = service.content(product);
        assertTrue(text.contains("Football / Balls")); assertTrue(text.contains("Brand"));
        product.setPrice(new BigDecimal("999999")); product.setStockQuantity(999);
        assertEquals(text, service.content(product));
    }

    @Test
    void manualBatchIsBoundedSkipsValidAndContinuesAfterOneProductFails() {
        settings.setBatchDelayMs(0);
        Product valid = Product.builder().id("valid").embedding(Collections.nCopies(3072, 0.01)).build();
        Product next = Product.builder().id("next").version(0L).name("Next").build();
        when(mongo.find(any(Query.class), eq(Product.class))).thenReturn(List.of(valid, product, next));
        when(model.embed(anyString())).thenThrow(new IllegalStateException("Quota")).thenReturn(vector());
        var batch = service.backfill(0, 3);
        assertEquals(List.of(ProductEmbeddingService.Status.SKIPPED, ProductEmbeddingService.Status.FAILED,
                ProductEmbeddingService.Status.UPDATED), batch.items().stream().map(ProductEmbeddingService.Item::status).toList());
        verify(model, times(2)).embed(anyString());
        assertThrows(IllegalArgumentException.class, () -> service.backfill(0, 1000));
    }
}
