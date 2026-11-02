package backend.controller;

import backend.configure.JwtAuthenticationFilter;
import backend.configure.SecurityConfig;
import backend.configure.SecurityErrorHandler;
import backend.exception.GlobalExceptionHandler;
import backend.model.Category;
import backend.model.Product;
import backend.model.ProductStatus;
import backend.model.SubCategory;
import backend.repository.CategoryRepository;
import backend.repository.ProductRepository;
import backend.service.JwtService;
import backend.service.MediaService;
import backend.service.ProductService;
import backend.service.TokenSessionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import backend.repository.ProductSearchFilter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.mockito.ArgumentCaptor;
import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.PageImpl;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real controller/service/security; native Mongo query behavior has a separate isolated integration test. */
@WebMvcTest(properties = {"app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256",
        "app.jwt.expiration-ms=60000", "app.jwt.refresh-expiration-ms=3600000", "logging.level.root=WARN"})
@ContextConfiguration(classes = {ProductController.class, AdminProductController.class, ProductService.class,
        SecurityConfig.class, SecurityErrorHandler.class, JwtAuthenticationFilter.class, JwtService.class,
        GlobalExceptionHandler.class})
class ProductCatalogControllerTest {
    private static final List<ProductStatus> VISIBLE = List.of(ProductStatus.ACTIVE, ProductStatus.OUT_OF_STOCK);
    @Autowired MockMvc mvc;
    @MockitoBean ProductRepository products;
    @MockitoBean CategoryRepository categories;
    @MockitoBean MediaService media;
    @MockitoBean backend.service.CatalogReferenceWrites referenceWrites;
    @MockitoBean backend.service.AdminWrites adminWrites;
    @MockitoBean TokenSessionService sessions;

    @ParameterizedTest
    @ValueSource(strings = {"/api/products", "/api/products/search?name=Racket",
            "/api/products/category/category", "/api/products/subcategory/sub"})
    void publicListsUseVisibilityQueryEvenWhenStatusOverrideIsRequested(String path) throws Exception {
        var visible = List.of(product("active", ProductStatus.ACTIVE), product("sold-out", ProductStatus.OUT_OF_STOCK));
        when(products.findProducts(any(), any())).thenAnswer(invocation -> new PageImpl<>(visible, invocation.getArgument(1), 2));
        when(categories.existsBySubCategories_Id("sub")).thenReturn(true);
        when(categories.findById("category")).thenReturn(Optional.of(Category.builder().id("category")
                .subCategories(List.of(SubCategory.builder().id("sub").name("Tennis").build())).build()));

        mvc.perform(get(path).param("status", "INACTIVE").param("includeDeleted", "true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].id").value("active"))
                .andExpect(jsonPath("$.data.content[1].status").value("OUT_OF_STOCK"))
                .andExpect(jsonPath("$.data.content[0].deletedAt").doesNotExist());
        verify(products).findProducts(argThat(filter -> VISIBLE.equals(filter.statuses()) && !filter.includeDeleted()), any());
        verify(products, never()).findAll();
        verify(products, never()).findBySubCategoryId(anyString());
        verify(products, never()).findByNameContainingIgnoreCase(anyString());
        verifyNoInteractions(media);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "OUT_OF_STOCK"})
    void publicDetailAllowsSellableAndSoldOutProducts(String state) throws Exception {
        Product product = product("visible", ProductStatus.valueOf(state));
        product.setStockQuantity(0);
        when(products.findByIdAndStatusInAndDeletedAtIsNull("visible", VISIBLE)).thenReturn(Optional.of(product));
        mvc.perform(get("/api/products/visible")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stockQuantity").value(0));
        verify(products, never()).findById(anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"inactive", "deleted", "missing", "missing-status"})
    void hiddenAndMissingProductsShareTheSame404(String id) throws Exception {
        mvc.perform(get("/api/products/" + id)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Không tìm thấy sản phẩm"))
                .andExpect(jsonPath("$.data").isEmpty());
        verify(products).findByIdAndStatusInAndDeletedAtIsNull(id, VISIBLE);
        verify(products, never()).findById(anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"USER", "ADMIN"})
    void publicDetailDoesNotBypassVisibilityForAuthenticatedUsers(String role) throws Exception {
        mvc.perform(get("/api/products/inactive").with(user("account").roles(role)))
                .andExpect(status().isNotFound());
        verify(products).findByIdAndStatusInAndDeletedAtIsNull("inactive", VISIBLE);
        verify(products, never()).findById(anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/admin/products", "/api/admin/products/inactive"})
    void adminReadsRequireAuthentication(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
        verifyNoInteractions(products, categories, media);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/admin/products", "/api/admin/products/inactive"})
    void regularUsersCannotReadAdminCatalog(String path) throws Exception {
        mvc.perform(get(path).with(user("account").roles("USER"))).andExpect(status().isForbidden());
        verifyNoInteractions(products, categories, media);
    }

    @Test
    void adminListIncludesInactiveAndDeletedProductsButNotInternalMediaIds() throws Exception {
        Product deleted = product("deleted", ProductStatus.ACTIVE);
        deleted.setDeletedAt(LocalDateTime.of(2026, 10, 4, 0, 0));
        deleted.setImagePublicIds(List.of("internal-media-id"));
        when(products.findProducts(any(), any())).thenAnswer(invocation -> new PageImpl<>(List.of(product("inactive", ProductStatus.INACTIVE), deleted), invocation.getArgument(1), 2));
        mvc.perform(get("/api/admin/products").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].status").value("INACTIVE"))
                .andExpect(jsonPath("$.data.content[1].deletedAt").exists())
                .andExpect(jsonPath("$.data.content[1].imagePublicIds").doesNotExist());
        verify(products).findProducts(argThat(filter -> filter.statuses() == null && filter.includeDeleted()), any());
        verifyNoInteractions(media);
    }

    @Test
    void adminCanReadInactiveProductById() throws Exception {
        when(products.findById("inactive")).thenReturn(Optional.of(product("inactive", ProductStatus.INACTIVE)));
        mvc.perform(get("/api/admin/products/inactive").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("INACTIVE"));
        verify(products).findById("inactive");
    }

    @Test
    void missingAdminProductReturns404() throws Exception {
        mvc.perform(get("/api/admin/products/missing").with(user("admin").roles("ADMIN")))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @CsvSource({"page,-1", "page,10001", "page,nope", "size,0", "size,101", "size,nope",
            "sortBy,password", "sortBy,$where", "direction,sideways", "minPrice,-0.01", "maxPrice,-1",
            "minPrice,nope", "maxPrice,1000000000000000", "categoryId,' '", "subCategoryId,' '"})
    void invalidSearchParametersReturn400BeforeRepositoryAccess(String key, String value) throws Exception {
        mvc.perform(get("/api/products").param(key, value)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400));
        verifyNoInteractions(products, categories, media);
    }

    @Test
    void invalidRangeReturnsStructured400() throws Exception {
        mvc.perform(get("/api/products").param("minPrice", "100").param("maxPrice", "10"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.priceRangeValid").exists());
        verifyNoInteractions(products, categories, media);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void searchAliasRequiresNonBlankName(String name) throws Exception {
        mvc.perform(get("/api/products/search").param("name", name)).andExpect(status().isBadRequest());
        verifyNoInteractions(products, categories, media);
    }

    @Test
    void missingSearchNameReturns400() throws Exception {
        mvc.perform(get("/api/products/search")).andExpect(status().isBadRequest());
        verifyNoInteractions(products, categories, media);
    }

    @Test
    void filtersAndPagingReachRepositoryWithoutLoadingAllProducts() throws Exception {
        when(products.findProducts(any(), any())).thenAnswer(invocation -> Page.empty(invocation.getArgument(1)));
        mvc.perform(get("/api/products").param("name", " Racket.* ").param("brand", " Yonex ")
                        .param("minPrice", "50").param("maxPrice", "200").param("page", "2").param("size", "10")
                        .param("sortBy", "price").param("direction", "ASC"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content").isArray())
                .andExpect(jsonPath("$.data.page").value(2)).andExpect(jsonPath("$.data.size").value(10));
        var filter = ArgumentCaptor.forClass(ProductSearchFilter.class);
        var pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(products).findProducts(filter.capture(), pageable.capture());
        org.assertj.core.api.Assertions.assertThat(filter.getValue().name()).isEqualTo("Racket.*");
        org.assertj.core.api.Assertions.assertThat(filter.getValue().brand()).isEqualTo("Yonex");
        org.assertj.core.api.Assertions.assertThat(filter.getValue().minPrice()).isEqualByComparingTo("50");
        org.assertj.core.api.Assertions.assertThat(filter.getValue().maxPrice()).isEqualByComparingTo("200");
        org.assertj.core.api.Assertions.assertThat(pageable.getValue().getOffset()).isEqualTo(20);
        org.assertj.core.api.Assertions.assertThat(pageable.getValue().getSort().getOrderFor("price").isAscending()).isTrue();
        org.assertj.core.api.Assertions.assertThat(pageable.getValue().getSort().getOrderFor("id").isAscending()).isTrue();
        verify(products, never()).findAll();
    }

    @Test
    void defaultPagingAndSortAreBoundedAndStable() throws Exception {
        when(products.findProducts(any(), any())).thenAnswer(invocation -> Page.empty(invocation.getArgument(1)));
        mvc.perform(get("/api/products")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(0)).andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value(0)).andExpect(jsonPath("$.data.totalPages").value(0))
                .andExpect(jsonPath("$.data.first").value(true)).andExpect(jsonPath("$.data.last").value(true));
        verify(products).findProducts(any(), argThat(page -> page.getSort().getOrderFor("createdAt").isDescending()
                && page.getSort().getOrderFor("id").isAscending()));
    }

    @Test
    void adminCanNarrowStatusAndExcludeDeletedWithoutWeakeningSecurity() throws Exception {
        when(products.findProducts(any(), any())).thenAnswer(invocation -> Page.empty(invocation.getArgument(1)));
        mvc.perform(get("/api/admin/products").with(user("admin").roles("ADMIN"))
                        .param("status", "INACTIVE").param("includeDeleted", "false"))
                .andExpect(status().isOk());
        verify(products).findProducts(argThat(filter -> List.of(ProductStatus.INACTIVE).equals(filter.statuses())
                && !filter.includeDeleted()), any());
    }

    @Test
    void invalidAdminEnumIs400WhileAnonymousRemains401() throws Exception {
        mvc.perform(get("/api/admin/products").param("status", "UNKNOWN")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/products").param("status", "UNKNOWN").with(user("admin").roles("ADMIN")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(products, categories, media);
    }

    private Product product(String id, ProductStatus state) {
        return Product.builder().id(id).name("Racket").subCategoryId("sub").status(state).stockQuantity(2).build();
    }
}
