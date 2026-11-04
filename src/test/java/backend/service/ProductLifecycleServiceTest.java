package backend.service;

import backend.dto.product.ProductRequest;
import backend.exception.ResourceConflictException;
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
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.BadCredentialsException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductLifecycleServiceTest {
    private static final LocalDateTime ORIGINAL_TIME = LocalDateTime.of(2026, 10, 1, 0, 0);
    private static final List<String> IMAGES = List.of("https://example.com/original.png");
    private static final List<String> PUBLIC_IDS = List.of("WWWJAVA/managed/original");
    @Mock private ProductEmbeddingService embeddings;
    @Mock ProductRepository products;
    @Mock CategoryRepository categories;
    @Mock MediaService media;
    @Mock CatalogReferenceWrites referenceWrites;
    @Mock AdminWrites adminWrites;
    @InjectMocks ProductService service;
    Product product;

    @BeforeEach
    void setup() {
        lenient().doAnswer(call -> { products.save(call.getArgument(0)); return null; }).when(adminWrites).deleteProduct(any(), anyString());
        lenient().when(referenceWrites.saveProduct(any(Product.class), anyBoolean(), anyString()))
                .thenAnswer(call -> products.save(call.getArgument(0)));
        product = Product.builder().id("product").version(4L).subCategoryId("sub").name("Racket")
                .brand("Yonex").description("Original").price(BigDecimal.TEN).stockQuantity(4)
                .imageUrls(IMAGES).imagePublicIds(PUBLIC_IDS).status(ProductStatus.ACTIVE)
                .createdAt(ORIGINAL_TIME).updatedAt(ORIGINAL_TIME).build();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void lifecycleRequiresAuthenticatedActorBeforeReading(String actor) {
        assertThatThrownBy(() -> service.deleteProduct("product", actor)).isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> service.restoreProduct("product", actor)).isInstanceOf(BadCredentialsException.class);
        verifyNoInteractions(products, categories, media);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "OUT_OF_STOCK", "INACTIVE"})
    void deletionRetainsDocumentMetadataAndImagesAndStopsSelling(String originalStatus) {
        product.setStatus(ProductStatus.valueOf(originalStatus));
        findProduct();
        service.deleteProduct("product", "deleter");
        assertThat(product.getDeletedAt()).isEqualTo(product.getLastDeletedAt()).isNotNull();
        assertThat(product.getLastDeletedBy()).isEqualTo("deleter");
        assertThat(product.getUpdatedAt()).isEqualTo(product.getDeletedAt());
        assertPreserved();
        assertThat(product.getStatus()).isEqualTo(ProductStatus.INACTIVE);
        verify(products).save(product);
        verify(products, never()).delete(any(Product.class));
        verifyNoInteractions(categories, media);
    }

    @Test
    void repeatedDeletionDoesNotRewriteAuditOrTimestamp() {
        deleted();
        findProduct();
        service.deleteProduct("product", "different-admin");
        assertThat(product.getDeletedAt()).isEqualTo(ORIGINAL_TIME);
        assertThat(product.getLastDeletedBy()).isEqualTo("original-deleter");
        assertThat(product.getUpdatedAt()).isEqualTo(ORIGINAL_TIME);
        verify(products, never()).save(any());
        verifyNoInteractions(categories, media);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "OUT_OF_STOCK", "INACTIVE"})
    void restoreAlwaysStopsSellingAndRetainsLatestDeletionAudit(String originalStatus) {
        deleted();
        product.setStatus(ProductStatus.valueOf(originalStatus));
        findProduct();
        when(categories.existsBySubCategories_Id("sub")).thenReturn(true);
        saveProduct();
        var dto = service.restoreProduct("product", "restorer");
        assertThat(product.getDeletedAt()).isNull();
        assertThat(dto.getStatus()).isEqualTo(ProductStatus.INACTIVE);
        assertThat(dto.getDeletedAt()).isNull();
        assertThat(dto.getLifecycleAudit().lastDeletedBy()).isEqualTo("original-deleter");
        assertThat(dto.getLifecycleAudit().lastDeletedAt()).isEqualTo(ORIGINAL_TIME);
        assertThat(dto.getLifecycleAudit().lastRestoredBy()).isEqualTo("restorer");
        assertThat(dto.getLifecycleAudit().lastRestoredAt()).isEqualTo(product.getUpdatedAt()).isNotNull();
        assertPreserved();
        verifyNoInteractions(media);
    }

    @Test
    void restoringLegacyDeletionPreservesKnownTimeWithoutInventingActor() {
        product.setDeletedAt(ORIGINAL_TIME);
        findProduct();
        when(categories.existsBySubCategories_Id("sub")).thenReturn(true);
        saveProduct();
        var dto = service.restoreProduct("product", "restorer");
        assertThat(dto.getLifecycleAudit().lastDeletedAt()).isEqualTo(ORIGINAL_TIME);
        assertThat(dto.getLifecycleAudit().lastDeletedBy()).isNull();
        assertThat(dto.getLifecycleAudit().lastRestoredBy()).isEqualTo("restorer");
    }

    @Test
    void nextDeletionKeepsLastRestoreButUpdatesLatestDeleteAudit() {
        product.setLastRestoredAt(ORIGINAL_TIME);
        product.setLastRestoredBy("previous-restorer");
        findProduct();
        service.deleteProduct("product", "next-deleter");
        assertThat(product.getLastDeletedBy()).isEqualTo("next-deleter");
        assertThat(product.getLastRestoredBy()).isEqualTo("previous-restorer");
        assertThat(product.getLastRestoredAt()).isEqualTo(ORIGINAL_TIME);
    }

    @Test
    void missingRestoreTargetReturns404() {
        assertThatThrownBy(() -> service.restoreProduct("missing", "admin")).isInstanceOf(ResourceNotFoundException.class);
        verify(products, never()).save(any());
        verifyNoInteractions(categories, media);
    }

    @Test
    void restoreLiveProductDoesNotChangeStatusOrAudit() {
        findProduct();
        assertThatThrownBy(() -> service.restoreProduct("product", "admin")).isInstanceOf(ResourceConflictException.class);
        assertThat(product.getStatus()).isEqualTo(ProductStatus.ACTIVE);
        assertThat(product.getLastRestoredAt()).isNull();
        verify(products, never()).save(any());
        verifyNoInteractions(categories, media);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "missing-sub"})
    void restoreBrokenReferenceFailsBeforeChangingDeletionState(String subId) {
        deleted();
        product.setSubCategoryId(subId);
        findProduct();
        assertThatThrownBy(() -> service.restoreProduct("product", "admin")).isInstanceOf(ResourceConflictException.class);
        assertThat(product.getDeletedAt()).isEqualTo(ORIGINAL_TIME);
        assertThat(product.getLastRestoredAt()).isNull();
        verify(products, never()).save(any());
        verifyNoInteractions(media);
    }

    @Test
    void updateDeletedProductFailsBeforeReferenceCheckOrUpload() {
        deleted();
        findProduct();
        assertThatThrownBy(() -> service.updateProduct("product", request(), "admin")).isInstanceOf(ResourceConflictException.class);
        assertThat(product.getName()).isEqualTo("Racket");
        verify(products, never()).save(any());
        verifyNoInteractions(categories, media);
    }

    @ParameterizedTest
    @ValueSource(strings = {"delete", "restore"})
    void lifecyclePropagatesVersionConflictWithoutCleanup(String operation) {
        if (operation.equals("restore")) {
            deleted();
            when(categories.existsBySubCategories_Id("sub")).thenReturn(true);
        }
        findProduct();
        when(products.save(product)).thenThrow(new OptimisticLockingFailureException("stale"));
        assertThatThrownBy(() -> {
            if (operation.equals("delete")) service.deleteProduct("product", "admin");
            else service.restoreProduct("product", "admin");
        }).isInstanceOf(OptimisticLockingFailureException.class);
        verifyNoInteractions(media);
        verify(products, never()).delete(any(Product.class));
    }

    @Test
    void failedReplacementQueuesOnlyNewImagesNotImagesNeededForRestore() {
        findProduct();
        when(categories.existsBySubCategories_Id("sub")).thenReturn(true);
        ProductRequest request = request();
        when(media.uploadImages(request.getImages())).thenReturn(List.of(
                new CloudinaryService.UploadedImage("https://example.com/new.png", "WWWJAVA/managed/new")));
        when(products.save(product)).thenThrow(new OptimisticLockingFailureException("deleted during upload"));
        assertThatThrownBy(() -> service.updateProduct("product", request, "admin")).isInstanceOf(OptimisticLockingFailureException.class);
        verify(media).queue(List.of("WWWJAVA/managed/new"), "PRODUCT_SAVE_FAILED");
        verify(media, never()).queue(eq(PUBLIC_IDS), anyString());
    }

    @Test
    void successfulReplacementQueuesOldImagesOnlyAfterSaving() {
        findProduct();
        when(categories.existsBySubCategories_Id("sub")).thenReturn(true);
        ProductRequest request = request();
        when(media.uploadImages(request.getImages())).thenReturn(List.of(
                new CloudinaryService.UploadedImage("https://example.com/new.png", "WWWJAVA/managed/new")));
        saveProduct();
        var dto = service.updateProduct("product", request, "admin");
        assertThat(dto.getImageUrls()).containsExactly("https://example.com/new.png");
        var order = inOrder(products, media);
        order.verify(products).findById("product");
        order.verify(media).uploadImages(request.getImages());
        order.verify(products).save(product);
        order.verify(media).queue(PUBLIC_IDS, "PRODUCT_IMAGES_REPLACED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"create", "update"})
    void unresolvedDatabaseOutcomeNeverQueuesPotentiallyCommittedImages(String action) {
        if (action.equals("update")) findProduct();
        when(categories.existsBySubCategories_Id("sub")).thenReturn(true);
        ProductRequest request = request();
        when(media.uploadImages(request.getImages())).thenReturn(List.of(
                new CloudinaryService.UploadedImage("https://example.com/new.png", "WWWJAVA/managed/new")));
        when(referenceWrites.saveProduct(any(Product.class), eq(false), anyString()))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("Unresolved commit"));
        assertThatThrownBy(() -> {
            if (action.equals("create")) service.createProduct(request, "admin");
            else service.updateProduct("product", request, "admin");
        }).isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
        verify(media, never()).queue(anyList(), anyString());
    }

    @Test
    void metadataReplacementTrimsSearchableTextClearsOmittedOptionalFieldsAndPreservesAuditAndImages() {
        product.setLastDeletedAt(ORIGINAL_TIME);
        product.setLastDeletedBy("past-deleter");
        findProduct();
        when(categories.existsBySubCategories_Id("sub")).thenReturn(true);
        saveProduct();
        var request = request();
        request.setImages(List.of());
        request.setSubCategoryId(" sub ");
        request.setName(" Updated racket ");
        request.setBrand("  ");
        request.setDescription(null);
        var dto = service.updateProduct("product", request, "admin");
        assertThat(dto.getName()).isEqualTo("Updated racket");
        assertThat(dto.getSubCategoryId()).isEqualTo("sub");
        assertThat(dto.getBrand()).isNull();
        assertThat(dto.getDescription()).isNull();
        assertThat(dto.getImageUrls()).isEqualTo(IMAGES);
        assertThat(product.getLastDeletedBy()).isEqualTo("past-deleter");
        assertThat(dto.getLifecycleAudit()).isNull();
        verifyNoInteractions(media);
    }

    private void deleted() {
        product.setDeletedAt(ORIGINAL_TIME);
        product.setLastDeletedAt(ORIGINAL_TIME);
        product.setLastDeletedBy("original-deleter");
    }

    private void assertPreserved() {
        assertThat(product.getId()).isEqualTo("product");
        assertThat(product.getSubCategoryId()).isEqualTo("sub");
        assertThat(product.getPrice()).isEqualTo(BigDecimal.TEN);
        assertThat(product.getStockQuantity()).isEqualTo(4);
        assertThat(product.getImageUrls()).isEqualTo(IMAGES);
        assertThat(product.getImagePublicIds()).isEqualTo(PUBLIC_IDS);
        assertThat(product.getCreatedAt()).isEqualTo(ORIGINAL_TIME);
    }

    private ProductRequest request() {
        ProductRequest request = new ProductRequest();
        request.setSubCategoryId("sub");
        request.setName("Updated");
        request.setPrice(BigDecimal.TEN);
        request.setStockQuantity(4);
        request.setStatus(ProductStatus.ACTIVE);
        request.setImages(List.of(new MockMultipartFile("images", "new.png", "image/png", new byte[]{1})));
        return request;
    }

    private void findProduct() { when(products.findById("product")).thenReturn(Optional.of(product)); }
    private void saveProduct() { when(products.save(any(Product.class))).thenAnswer(invocation -> invocation.getArgument(0)); }
}
