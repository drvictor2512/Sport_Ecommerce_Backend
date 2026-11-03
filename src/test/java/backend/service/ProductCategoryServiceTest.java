package backend.service;

import backend.dto.product.ProductDTO;
import backend.dto.product.ProductSearchRequest;
import backend.exception.ResourceNotFoundException;
import backend.model.Category;
import backend.model.Product;
import backend.model.ProductStatus;
import backend.repository.CategoryRepository;
import backend.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductCategoryServiceTest {
    @Mock private ProductEmbeddingService embeddings;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private CategoryRepository categoryRepository;
    @Mock
    private CloudinaryService cloudinaryService;
    @InjectMocks
    private ProductService productService;

    @Test
    void productsAreFetchedByStableSubcategoryIdWithoutLoadingAllCategories() {
        when(categoryRepository.existsBySubCategories_Id("tennis-id")).thenReturn(true);
        when(productRepository.findProducts(any(), any())).thenAnswer(invocation -> new PageImpl<>(List.of(
                Product.builder().id("product-id").subCategoryId("tennis-id").name("Racket").status(ProductStatus.ACTIVE).build()), invocation.getArgument(1), 1));

        List<ProductDTO> products = productService.getProductsBySubCategory("tennis-id", new ProductSearchRequest()).content();

        assertEquals("product-id", products.getFirst().getId());
        assertEquals("tennis-id", products.getFirst().getSubCategoryId());
        verify(categoryRepository, never()).findAll();
        verifyNoInteractions(cloudinaryService);
    }

    @Test
    void unknownSubcategoryIsRejectedBeforeQueryingProducts() {
        when(categoryRepository.existsBySubCategories_Id("unknown-id")).thenReturn(false);

        assertThrows(ResourceNotFoundException.class, () -> productService.getProductsBySubCategory("unknown-id", new ProductSearchRequest()));

        verifyNoInteractions(productRepository, cloudinaryService);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void blankSubcategoryIdIsRejectedWithoutDatabaseQueries(String id) {
        assertThrows(IllegalArgumentException.class, () -> productService.getProductsBySubCategory(id, new ProductSearchRequest()));

        verifyNoInteractions(categoryRepository, productRepository, cloudinaryService);
    }

    @Test
    void missingCategoryCannotBeUsedToListProducts() {
        assertThrows(ResourceNotFoundException.class, () -> productService.getProductsByCategory("missing-id", new ProductSearchRequest()));

        verify(categoryRepository).findById("missing-id");
        verifyNoInteractions(productRepository, cloudinaryService);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void existingCategoryWithoutSubcategoriesReturnsAnEmptyList(boolean missingList) {
        Category category = Category.builder().id("category-id").subCategories(missingList ? null : List.of()).build();
        when(categoryRepository.findById(category.getId())).thenReturn(Optional.of(category));

        assertTrue(productService.getProductsByCategory(category.getId(), new ProductSearchRequest()).content().isEmpty());

        verifyNoInteractions(productRepository, cloudinaryService);
    }

    @Test
    void existingSubcategoryWithoutProductsReturnsAnEmptyList() {
        when(categoryRepository.existsBySubCategories_Id("tennis-id")).thenReturn(true);
        when(productRepository.findProducts(any(), any())).thenAnswer(invocation -> Page.empty(invocation.getArgument(1)));

        assertTrue(productService.getProductsBySubCategory("tennis-id", new ProductSearchRequest()).content().isEmpty());

        verify(productRepository).findProducts(argThat(filter -> filter.subCategoryIds().equals(List.of("tennis-id"))), any());
        verifyNoInteractions(cloudinaryService);
    }

    @Test
    void searchWithNoMatchesReturnsAnEmptyList() {
        when(productRepository.findProducts(any(), any())).thenAnswer(invocation -> Page.empty(invocation.getArgument(1)));
        ProductSearchRequest request = new ProductSearchRequest();
        request.setName("unknown-name");
        assertTrue(productService.searchProducts(request).content().isEmpty());

        verify(productRepository).findProducts(argThat(filter -> "unknown-name".equals(filter.name())), any());
        verifyNoInteractions(categoryRepository, cloudinaryService);
    }
}
