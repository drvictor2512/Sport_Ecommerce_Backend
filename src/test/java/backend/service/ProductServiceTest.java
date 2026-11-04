package backend.service;

import backend.dto.product.ProductRequest;
import backend.exception.ResourceNotFoundException;
import backend.model.Product;
import backend.model.ProductStatus;
import backend.repository.CategoryRepository;
import backend.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {
    private static final LocalDateTime ORIGINAL_TIME = LocalDateTime.of(2026, 10, 1, 0, 0);
    private static final List<String> ORIGINAL_IMAGES = List.of("https://example.com/original.png");
    @Mock private ProductEmbeddingService embeddings;
    @Mock private ProductRepository repository;
    @Mock private CategoryRepository categoryRepository;
    @Mock private MediaService cloudinaryService;
    @Mock private CatalogReferenceWrites referenceWrites;
    @Mock AdminWrites adminWrites;
    @InjectMocks private ProductService service;
    private Product product;

    @BeforeEach
    void setUp() {
        lenient().doAnswer(call -> { repository.save(call.getArgument(0)); return null; }).when(adminWrites).deleteProduct(any(), anyString());
        lenient().when(referenceWrites.saveProduct(any(Product.class), anyBoolean(), anyString()))
                .thenAnswer(call -> repository.save(call.getArgument(0)));
        product = Product.builder().id("product-id").subCategoryId("tennis-id").name("Racket")
                .description("Original description").brand("Original brand").price(BigDecimal.TEN)
                .stockQuantity(4).imageUrls(ORIGINAL_IMAGES).status(ProductStatus.ACTIVE)
                .createdAt(ORIGINAL_TIME).updatedAt(ORIGINAL_TIME).build();
    }

    @Test
    void missingProductCannotBeRead() {
        var exception = assertThrows(ResourceNotFoundException.class, () -> service.getProductById("missing-id"));

        assertEquals("Không tìm thấy sản phẩm", exception.getMessage());
        verify(repository).findByIdAndStatusInAndDeletedAtIsNull("missing-id", List.of(ProductStatus.ACTIVE, ProductStatus.OUT_OF_STOCK));
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(categoryRepository, cloudinaryService);
    }

    @Test
    void missingProductCannotBeUpdatedBeforeCheckingReferencesOrUploading() {
        assertThrows(ResourceNotFoundException.class, () -> service.updateProduct("missing-id", request("tennis-id"), "admin"));

        verify(repository).findById("missing-id");
        verify(repository, never()).save(any());
        verifyNoInteractions(categoryRepository, cloudinaryService);
    }

    @Test
    void missingProductCannotBeDeleted() {
        assertThrows(ResourceNotFoundException.class, () -> service.deleteProduct("missing-id", "admin-id"));

        verify(repository).findById("missing-id");
        verify(repository, never()).delete(any(Product.class));
        verifyNoInteractions(categoryRepository, cloudinaryService);
    }

    @Test
    void existingProductCanStillBeRead() {
        when(repository.findByIdAndStatusInAndDeletedAtIsNull(product.getId(), List.of(ProductStatus.ACTIVE, ProductStatus.OUT_OF_STOCK)))
                .thenReturn(Optional.of(product));

        var result = service.getProductById(product.getId());

        assertEquals(product.getId(), result.getId());
        assertEquals("Racket", result.getName());
        assertEquals(ORIGINAL_IMAGES, result.getImageUrls());
        assertEquals(ORIGINAL_TIME, result.getCreatedAt());
        verifyNoInteractions(categoryRepository, cloudinaryService);
    }

    @Test
    void existingProductCanBeSoftDeletedWithoutRemovingItsImages() {
        findProduct();

        service.deleteProduct(product.getId(), "admin-id");

        verify(repository).save(product);
        assertNotNull(product.getDeletedAt());
        assertEquals(ProductStatus.INACTIVE, product.getStatus());
        assertEquals(product.getDeletedAt(), product.getLastDeletedAt());
        assertEquals("admin-id", product.getLastDeletedBy());
        assertEquals(ORIGINAL_IMAGES, product.getImageUrls());
        verify(repository, never()).delete(any(Product.class));
        verifyNoInteractions(categoryRepository, cloudinaryService);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "missing-subcategory"})
    void invalidSubcategoryInRequestRemainsBadInputBeforeCreateOrUpdate(String subCategoryId) {
        ProductRequest request = request(subCategoryId);
        assertThrows(IllegalArgumentException.class, () -> service.createProduct(request, "admin"));
        findProduct();
        assertThrows(IllegalArgumentException.class, () -> service.updateProduct(product.getId(), request, "admin"));

        assertEquals("tennis-id", product.getSubCategoryId());
        assertEquals("Racket", product.getName());
        assertEquals("Original description", product.getDescription());
        assertEquals("Original brand", product.getBrand());
        assertEquals(BigDecimal.TEN, product.getPrice());
        assertEquals(4, product.getStockQuantity());
        assertEquals(ProductStatus.ACTIVE, product.getStatus());
        assertEquals(ORIGINAL_IMAGES, product.getImageUrls());
        assertEquals(ORIGINAL_TIME, product.getUpdatedAt());
        verify(repository, never()).save(any());
        verifyNoInteractions(cloudinaryService);
        if (subCategoryId == null || subCategoryId.isBlank()) {
            verifyNoInteractions(categoryRepository);
        }
    }

    @Test
    void existingProductCanStillBeUpdatedWithoutUploadingImages() {
        findProduct();
        when(categoryRepository.existsBySubCategories_Id("tennis-id")).thenReturn(true);
        stubSave();

        var result = service.updateProduct(product.getId(), request("tennis-id"), "admin");

        assertEquals("Updated racket", result.getName());
        assertEquals(ORIGINAL_IMAGES, result.getImageUrls());
        assertEquals(ORIGINAL_TIME, result.getCreatedAt());
        assertNotEquals(ORIGINAL_TIME, result.getUpdatedAt());
        verifyNoInteractions(cloudinaryService);
    }

    @Test
    void existingSubcategoryStillAllowsCreation() {
        when(categoryRepository.existsBySubCategories_Id("tennis-id")).thenReturn(true);
        ProductRequest request = request("tennis-id");
        MockMultipartFile image = new MockMultipartFile("images", "test.png", "image/png", new byte[]{1});
        request.setImages(List.of(image));
        when(cloudinaryService.uploadImages(List.of(image)))
                .thenReturn(List.of(new CloudinaryService.UploadedImage("https://example.com/new.png", "new-id")));
        stubSave();

        var result = service.createProduct(request, "admin");

        assertEquals("tennis-id", result.getSubCategoryId());
        assertEquals("Updated racket", result.getName());
        assertEquals(List.of("https://example.com/new.png"), result.getImageUrls());
        assertNotNull(result.getCreatedAt());
        verify(cloudinaryService).uploadImages(List.of(image));
    }

    private ProductRequest request(String subCategoryId) {
        ProductRequest request = new ProductRequest();
        request.setSubCategoryId(subCategoryId);
        request.setName("Updated racket");
        request.setDescription("Changed description");
        request.setBrand("Changed brand");
        request.setPrice(new BigDecimal("100"));
        request.setStockQuantity(5);
        request.setStatus(ProductStatus.ACTIVE);
        return request;
    }

    @Test
    void priceAndStockOnlyUpdateDoesNotRegenerateOrRemoveEmbedding() {
        findProduct(); stubSave();
        when(categoryRepository.existsBySubCategories_Id("tennis-id")).thenReturn(true);
        product.setEmbedding(java.util.Collections.nCopies(3072, 0.01));
        ProductRequest input = request("tennis-id");
        input.setName(product.getName()); input.setDescription(product.getDescription()); input.setBrand(product.getBrand());
        service.updateProduct(product.getId(), input, "admin");
        verifyNoInteractions(embeddings);
        assertEquals(3072, product.getEmbedding().size());
    }

    @Test
    void descriptionChangeRemovesOldVectorBeforeSavingAndSynchronizesAfterCommit() {
        findProduct(); stubSave();
        when(categoryRepository.existsBySubCategories_Id("tennis-id")).thenReturn(true);
        product.setEmbedding(java.util.Collections.nCopies(3072, 0.01));
        when(embeddings.synchronizeSafely(any())).thenAnswer(call -> {
            assertNull(((Product) call.getArgument(0)).getEmbedding());
            return ProductEmbeddingService.Status.FAILED;
        });
        var result = service.updateProduct(product.getId(), request("tennis-id"), "admin");
        assertEquals("Changed description", result.getDescription());
        var ordered = inOrder(referenceWrites, embeddings);
        ordered.verify(referenceWrites).saveProduct(any(), eq(false), eq("admin"));
        ordered.verify(embeddings).synchronizeSafely(product);
    }

    private void findProduct() {
        when(repository.findById(product.getId())).thenReturn(Optional.of(product));
    }

    private void stubSave() {
        when(repository.save(any(Product.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }
}
