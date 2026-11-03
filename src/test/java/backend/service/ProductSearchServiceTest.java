package backend.service;

import backend.dto.product.ProductSearchRequest;
import backend.model.Category;
import backend.model.SubCategory;
import backend.repository.CategoryRepository;
import backend.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductSearchServiceTest {
    @Mock private ProductEmbeddingService embeddings;
    @Mock ProductRepository products;
    @Mock CategoryRepository categories;
    @Mock MediaService media;
    @InjectMocks ProductService service;

    @Test
    void categoryUsesOneInQueryAcrossDistinctSubcategoryIdsInsteadOfPerChildQueries() {
        when(categories.findById("category")).thenReturn(Optional.of(category()));
        when(products.findProducts(any(), any())).thenAnswer(invocation -> Page.empty(invocation.getArgument(1)));
        var result = service.getProductsByCategory("category", new ProductSearchRequest());
        assertThat(result.content()).isEmpty();
        verify(products).findProducts(argThat(filter -> filter.subCategoryIds().equals(List.of("one", "two"))), any());
        verify(products, never()).findBySubCategoryId(anyString());
        verify(categories).findById("category");
        verifyNoMoreInteractions(categories, products);
        verifyNoInteractions(media);
    }

    @Test
    void categoryAndSubcategoryFilterNarrowToOnlyTheSelectedChild() {
        when(categories.findById("category")).thenReturn(Optional.of(category()));
        when(products.findProducts(any(), any())).thenAnswer(invocation -> Page.empty(invocation.getArgument(1)));
        ProductSearchRequest request = new ProductSearchRequest(); request.setSubCategoryId("two");
        service.getProductsByCategory("category", request);
        verify(products).findProducts(argThat(filter -> filter.subCategoryIds().equals(List.of("two"))), any());
        verify(categories, never()).existsBySubCategories_Id(anyString());
    }

    @Test
    void childFromAnotherCategoryIsRejectedBeforeProductQuery() {
        when(categories.findById("category")).thenReturn(Optional.of(category()));
        ProductSearchRequest request = new ProductSearchRequest(); request.setSubCategoryId("other");
        assertThatThrownBy(() -> service.getProductsByCategory("category", request)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(products, media);
    }

    @Test
    void conflictingPathAndQueryIdsAreRejectedBeforeAllDatabaseReads() {
        ProductSearchRequest category = new ProductSearchRequest(); category.setCategoryId("other");
        ProductSearchRequest child = new ProductSearchRequest(); child.setSubCategoryId("other");
        assertThatThrownBy(() -> service.getProductsByCategory("category", category)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.getProductsBySubCategory("one", child)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(products, categories, media);
    }

    @Test
    void unsafeSortCannotReachRepositoryEvenWhenServiceIsCalledDirectly() {
        ProductSearchRequest request = new ProductSearchRequest(); request.setSortBy("imagePublicIds");
        assertThatThrownBy(() -> service.getAllProducts(request)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(products, categories, media);
    }

    private Category category() {
        return Category.builder().id("category").subCategories(List.of(SubCategory.builder().id("one").build(),
                SubCategory.builder().id("two").build(), SubCategory.builder().id("one").build())).build();
    }
}
