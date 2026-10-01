package backend.service;

import backend.dto.product.ProductDTO;
import backend.model.Product;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductCategoryServiceTest {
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
        when(productRepository.findBySubCategoryId("tennis-id"))
                .thenReturn(List.of(Product.builder().id("product-id").subCategoryId("tennis-id").name("Racket").build()));

        List<ProductDTO> products = productService.getProductsBySubCategory("tennis-id");

        assertEquals("product-id", products.getFirst().getId());
        assertEquals("tennis-id", products.getFirst().getSubCategoryId());
        verify(categoryRepository, never()).findAll();
        verifyNoInteractions(cloudinaryService);
    }

    @Test
    void unknownSubcategoryIsRejectedBeforeQueryingProducts() {
        when(categoryRepository.existsBySubCategories_Id("unknown-id")).thenReturn(false);

        assertThrows(IllegalArgumentException.class, () -> productService.getProductsBySubCategory("unknown-id"));

        verifyNoInteractions(productRepository, cloudinaryService);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void blankSubcategoryIdIsRejectedWithoutDatabaseQueries(String id) {
        assertThrows(IllegalArgumentException.class, () -> productService.getProductsBySubCategory(id));

        verifyNoInteractions(categoryRepository, productRepository, cloudinaryService);
    }
}
