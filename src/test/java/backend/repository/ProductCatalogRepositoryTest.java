package backend.repository;

import backend.model.Product;
import backend.model.ProductStatus;
import backend.dto.product.ProductSearchRequest;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;

import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;

class ProductCatalogRepositoryTest {
    @Test
    void countAndFindSharePredicatesButOnlyFindHasOffsetLimitAndSort() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        var repository = new ProductCatalogRepositoryImpl(mongo);
        ProductSearchRequest request = new ProductSearchRequest();
        request.setPage(2); request.setSize(3); request.setSortBy("price"); request.setDirection("asc");
        var filter = new ProductSearchFilter(".* [PRO]", "YONEX.*", List.of("sub-one", "sub-two"),
                new BigDecimal("50"), new BigDecimal("200"), List.of(ProductStatus.ACTIVE, ProductStatus.OUT_OF_STOCK), false);
        when(mongo.count(any(Query.class), eq(Product.class))).thenReturn(10L);
        when(mongo.find(any(Query.class), eq(Product.class))).thenReturn(List.of());

        var result = repository.findProducts(filter, request.toPageable());

        assertThat(result.getTotalElements()).isEqualTo(10);
        ArgumentCaptor<Query> countQuery = ArgumentCaptor.forClass(Query.class), findQuery = ArgumentCaptor.forClass(Query.class);
        verify(mongo).count(countQuery.capture(), eq(Product.class));
        verify(mongo).find(findQuery.capture(), eq(Product.class));
        assertThat(countQuery.getValue().getQueryObject()).isEqualTo(findQuery.getValue().getQueryObject());
        assertThat(countQuery.getValue().getSkip()).isZero();
        assertThat(countQuery.getValue().getLimit()).isZero();
        assertThat(countQuery.getValue().getSortObject()).isEmpty();
        assertThat(findQuery.getValue().getSkip()).isEqualTo(6);
        assertThat(findQuery.getValue().getLimit()).isEqualTo(3);
        assertThat(findQuery.getValue().getSortObject()).containsEntry("price", 1).containsEntry("id", 1);
        var criteria = findQuery.getValue().getQueryObject();
        assertThat(criteria).containsKeys("name", "brand", "status", "deletedAt", "subCategoryId", "price");
        var name = criteria.get("name", Pattern.class);
        assertThat(name.pattern()).isEqualTo(Pattern.quote(".* [PRO]"));
        assertThat(name.matcher("Anything").find()).isFalse();
    }

    @Test
    void adminWithoutFiltersHasNoImplicitStatusOrDeletionPredicate() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.find(any(Query.class), eq(Product.class))).thenReturn(List.of());
        new ProductCatalogRepositoryImpl(mongo).findProducts(new ProductSearchFilter(null, null, null, null, null, null, true),
                new ProductSearchRequest().toPageable());
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(Product.class));
        assertThat(query.getValue().getQueryObject()).isEmpty();
    }
}
