package backend.controller;

import backend.configure.JwtAuthenticationFilter;
import backend.configure.SecurityConfig;
import backend.configure.SecurityErrorHandler;
import backend.exception.GlobalExceptionHandler;
import backend.model.Product;
import backend.model.ProductStatus;
import backend.repository.CategoryRepository;
import backend.repository.ProductRepository;
import backend.service.JwtService;
import backend.service.MediaService;
import backend.service.ProductService;
import backend.service.TokenSessionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(properties = {"app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256",
        "app.jwt.expiration-ms=60000", "app.jwt.refresh-expiration-ms=3600000", "debug=false", "logging.level.root=WARN"})
@ContextConfiguration(classes = {ProductController.class, AdminProductController.class, ProductService.class,
        SecurityConfig.class, SecurityErrorHandler.class, JwtAuthenticationFilter.class, JwtService.class,
        GlobalExceptionHandler.class})
class ProductLifecycleControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean ProductRepository products;
    @MockitoBean CategoryRepository categories;
    @MockitoBean MediaService media;
    @MockitoBean backend.service.CatalogReferenceWrites referenceWrites;
    @MockitoBean backend.service.AdminWrites adminWrites;
    @MockitoBean TokenSessionService sessions;

    @org.junit.jupiter.api.BeforeEach
    void setupReferenceWriter() {
        lenient().doAnswer(call -> { products.save(call.getArgument(0)); return null; }).when(adminWrites).deleteProduct(any(), anyString());
        lenient().when(referenceWrites.saveProduct(any(Product.class), anyBoolean(), anyString()))
                .thenAnswer(call -> products.save(call.getArgument(0)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/products/product", "/api/admin/products/product", "/api/admin/products/product/restore"})
    void writesRequireCurrentAdminBeforeAnyRepositoryAccess(String path) throws Exception {
        HttpMethod method = path.endsWith("/restore") ? HttpMethod.POST : HttpMethod.DELETE;
        mvc.perform(request(method, path)).andExpect(status().isUnauthorized());
        mvc.perform(request(method, path).with(user("customer").roles("USER"))).andExpect(status().isForbidden());
        verifyNoInteractions(products, categories, media);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/products/product", "/api/admin/products/product"})
    void bothDeleteRoutesUseAuthenticatedIdNotClientSuppliedAudit(String path) throws Exception {
        Product product = product(false);
        when(products.findById("product")).thenReturn(Optional.of(product));
        mvc.perform(delete(path).with(user("real-admin").roles("ADMIN"))
                        .param("actorId", "forged-admin").param("deletedAt", "2000-01-01T00:00:00"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        assertThat(product.getLastDeletedBy()).isEqualTo("real-admin");
        assertThat(product.getLastDeletedAt()).isEqualTo(product.getDeletedAt()).isNotNull();
        verify(products).save(product);
        verify(products, never()).delete(any(Product.class));
        verifyNoInteractions(media, categories);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/products/product", "/api/admin/products/product"})
    void repeatedDeleteIs200AndDoesNotWrite(String path) throws Exception {
        Product product = product(true);
        when(products.findById("product")).thenReturn(Optional.of(product));
        mvc.perform(delete(path).with(user("new-admin").roles("ADMIN"))).andExpect(status().isOk());
        assertThat(product.getLastDeletedBy()).isEqualTo("original-admin");
        verify(products, never()).save(any());
        verifyNoInteractions(media, categories);
    }

    @Test
    void restoreReturnsInactiveProductAndLatestAuditWithoutInternalMediaFields() throws Exception {
        Product product = product(true);
        when(products.findById("product")).thenReturn(Optional.of(product));
        when(categories.existsBySubCategories_Id("sub")).thenReturn(true);
        when(products.save(product)).thenReturn(product);
        mvc.perform(post("/api/admin/products/product/restore").with(user("restoring-admin").roles("ADMIN"))
                        .param("actorId", "forged-admin").param("status", "ACTIVE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("INACTIVE"))
                .andExpect(jsonPath("$.data.deletedAt").doesNotExist())
                .andExpect(jsonPath("$.data.lifecycleAudit.lastDeletedBy").value("original-admin"))
                .andExpect(jsonPath("$.data.lifecycleAudit.lastRestoredBy").value("restoring-admin"))
                .andExpect(jsonPath("$.data.imageUrls[0]").value("https://example.com/original.png"))
                .andExpect(jsonPath("$.data.imagePublicIds").doesNotExist())
                .andExpect(jsonPath("$.data.version").doesNotExist());
        verifyNoInteractions(media);
    }

    @Test
    void restoreUndeletedReturns409WithoutWrite() throws Exception {
        when(products.findById("product")).thenReturn(Optional.of(product(false)));
        mvc.perform(post("/api/admin/products/product/restore").with(user("admin").roles("ADMIN")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.statusCode").value(409));
        verify(products, never()).save(any());
        verifyNoInteractions(categories, media);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/products/missing", "/api/admin/products/missing", "/api/admin/products/missing/restore"})
    void missingTargetsReturn404OnlyAfterAuthorization(String path) throws Exception {
        mvc.perform(request(path.endsWith("/restore") ? HttpMethod.POST : HttpMethod.DELETE, path)
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.statusCode").value(404));
        verify(products, never()).save(any());
        verifyNoInteractions(categories, media);
    }

    @Test
    void restoreBrokenCategoryReturns409WithoutClearingDeletedAt() throws Exception {
        Product product = product(true);
        when(products.findById("product")).thenReturn(Optional.of(product));
        mvc.perform(post("/api/admin/products/product/restore").with(user("admin").roles("ADMIN")))
                .andExpect(status().isConflict());
        assertThat(product.getDeletedAt()).isNotNull();
        verify(products, never()).save(any());
        verifyNoInteractions(media);
    }

    @Test
    void updatingDeletedProductReturns409BeforeUpload() throws Exception {
        when(products.findById("product")).thenReturn(Optional.of(product(true)));
        mvc.perform(multipart(HttpMethod.PUT, "/api/products/product").with(user("admin").roles("ADMIN"))
                        .param("subCategoryId", "sub").param("name", "Updated").param("price", "100")
                        .param("stockQuantity", "3").param("status", "ACTIVE"))
                .andExpect(status().isConflict());
        verify(products, never()).save(any());
        verifyNoInteractions(categories, media);
    }

    @ParameterizedTest
    @ValueSource(strings = {"delete", "restore"})
    void versionConflictsReturn409WithoutLeakingMongoDetails(String operation) throws Exception {
        Product product = product(operation.equals("restore"));
        when(products.findById("product")).thenReturn(Optional.of(product));
        if (operation.equals("restore")) when(categories.existsBySubCategories_Id("sub")).thenReturn(true);
        when(products.save(product)).thenThrow(new OptimisticLockingFailureException("private Mongo detail"));
        String path = "/api/admin/products/product" + (operation.equals("restore") ? "/restore" : "");
        mvc.perform(request(operation.equals("restore") ? HttpMethod.POST : HttpMethod.DELETE, path)
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.statusCode").value(409))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private Mongo detail"))));
        verifyNoInteractions(media);
    }

    @Test
    void publicReadsNeverExposePastLifecycleActorsEvenAfterRepublishing() throws Exception {
        Product product = product(false);
        product.setLastDeletedBy("private-admin");
        product.setLastDeletedAt(LocalDateTime.of(2026, 10, 4, 0, 0));
        when(products.findByIdAndStatusInAndDeletedAtIsNull(eq("product"), any())).thenReturn(Optional.of(product));
        when(products.findProducts(any(), any())).thenAnswer(inv ->
                new org.springframework.data.domain.PageImpl<>(List.of(product), inv.getArgument(1), 1));
        for (String path : List.of("/api/products/product", "/api/products", "/api/products/search?name=Racket")) {
            mvc.perform(get(path).with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private-admin"))))
                    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("lifecycleAudit"))));
        }
    }

    @Test
    void onlyManagementReadsExposeLatestLifecycleAudit() throws Exception {
        Product product = product(true);
        when(products.findById("product")).thenReturn(Optional.of(product));
        when(products.findProducts(any(), any())).thenAnswer(inv ->
                new org.springframework.data.domain.PageImpl<>(List.of(product), inv.getArgument(1), 1));
        mvc.perform(get("/api/admin/products/product").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.lifecycleAudit.lastDeletedBy").value("original-admin"));
        mvc.perform(get("/api/admin/products").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content[0].lifecycleAudit.lastDeletedBy").value("original-admin"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"name", "brand", "description", "subCategoryId"})
    void metadataSizeLimitsReturnStructured400BeforeServiceAccess(String field) throws Exception {
        var request = multipart(HttpMethod.PUT, "/api/products/product").with(user("admin").roles("ADMIN"));
        for (String key : List.of("name", "brand", "description", "subCategoryId")) {
            int max = switch (key) { case "name" -> 120; case "brand" -> 80; case "description" -> 5000; default -> 100; };
            request.param(key, key.equals(field) ? "x".repeat(max + 1) : "valid");
        }
        request.param("price", "100").param("stockQuantity", "3").param("status", "ACTIVE");
        mvc.perform(request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors." + field).exists());
        verifyNoInteractions(products, categories, media);
    }

    private Product product(boolean deleted) {
        LocalDateTime time = LocalDateTime.of(2026, 10, 4, 0, 0);
        return Product.builder().id("product").version(1L).subCategoryId("sub").name("Racket")
                .price(BigDecimal.TEN).stockQuantity(3).status(ProductStatus.ACTIVE)
                .imageUrls(List.of("https://example.com/original.png"))
                .imagePublicIds(List.of("WWWJAVA/managed/original"))
                .deletedAt(deleted ? time : null).lastDeletedAt(deleted ? time : null)
                .lastDeletedBy(deleted ? "original-admin" : null).build();
    }
}
