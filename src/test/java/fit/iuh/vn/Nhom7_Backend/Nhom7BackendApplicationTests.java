package fit.iuh.vn.Nhom7_Backend;

import backend.App;
import backend.controller.AuthController;
import backend.repository.CategoryRepository;
import backend.repository.CouponRepository;
import backend.repository.ProductRepository;
import backend.repository.UserRepository;
import com.mongodb.client.MongoClient;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = App.class)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Nhom7BackendApplicationTests {

    @Autowired
    private ApplicationContext applicationContext;
    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserRepository userRepository;
    @MockitoBean
    private CategoryRepository categoryRepository;
    @MockitoBean
    private ProductRepository productRepository;
    @MockitoBean
    private CouponRepository couponRepository;
    @MockitoBean private backend.repository.AuthSessionRepository authSessionRepository;
    @MockitoBean private backend.repository.CartRepository cartRepository;
    @MockitoBean private backend.repository.MediaCleanupRepository mediaCleanupRepository;
    @MockitoBean private org.springframework.data.mongodb.core.MongoTemplate mongoTemplate;

    @AfterEach
    void doesNotAccessDatabase() {
        verifyNoInteractions(userRepository, categoryRepository, productRepository, couponRepository, cartRepository);
    }

    @Test
    void contextLoads() {
        assertThat(applicationContext.getBean(AuthController.class)).isNotNull();
        assertThat(applicationContext.getBeansOfType(MongoClient.class)).isEmpty();
    }

    @Test
    void openApiDocumentsVerifiedReviewsPublicPrivacyAndPrivateVersionedWrites() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/orders/{orderId}/products/{productId}/review'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/orders/{orderId}/products/{productId}/review'].post.responses['200']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/products/{productId}/reviews'].get.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/products/{productId}/reviews/summary'].get.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/reviews/me'].get.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/admin/reviews/{id}/hide'].post.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.components.schemas.PublicReviewDTO.properties.orderId").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.PublicReviewDTO.properties.userId").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.UpdateReviewRequest.required", org.hamcrest.Matchers.hasItems("rating", "version")))
                .andExpect(jsonPath("$.components.schemas.HideReviewRequest.required", org.hamcrest.Matchers.hasItems("reason", "version")))
                .andExpect(jsonPath("$.components.schemas.ReviewSummaryDTO.properties.averageRating.type", org.hamcrest.Matchers.hasItem("null")));
    }

    @Test
    void openApiDocumentsVersionedReviewUnhide() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/admin/reviews/{id}/unhide'].post.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.components.schemas.UnhideReviewRequest.required", org.hamcrest.Matchers.hasItems("reason", "version")))
                .andExpect(jsonPath("$.components.schemas.PublicReviewDTO.properties.lastUnhiddenBy").doesNotExist());
    }

    @Test
    void openApiDocumentsAdminDashboardDateWindowAndNullableAverageWithoutPrivateOrderFields() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/admin/dashboard'].get.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/admin/dashboard'].get.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/admin/dashboard'].get.responses['503']").exists())
                .andExpect(jsonPath("$.components.schemas.DashboardDTO.properties.toExclusive.format").value("date"))
                .andExpect(jsonPath("$.components.schemas.DashboardRevenueDTO.properties.averageOrderValue.type", org.hamcrest.Matchers.hasItem("null")))
                .andExpect(jsonPath("$.components.schemas.DashboardDTO.properties.userId").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.DashboardDTO.properties.orders").doesNotExist());
    }

    @Test
    void openApiDocumentsCodCheckoutIdempotencyAndPrivateOrderRoutes() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/orders/checkout'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/orders/checkout'].post.responses['200']").exists())
                .andExpect(jsonPath("$.paths['/api/orders/checkout'].post.parameters[0].name").value("Idempotency-Key"))
                .andExpect(jsonPath("$.paths['/api/orders/checkout'].post.parameters[0].required").value(true))
                .andExpect(jsonPath("$.paths['/api/orders/{id}/cancel'].post.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/admin/orders/{id}/status'].put.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.components.schemas.CheckoutRequest.required", org.hamcrest.Matchers.hasItems("cartVersion", "recipient")))
                .andExpect(jsonPath("$.components.schemas.CartDTO.properties.cartVersion").exists())
                .andExpect(jsonPath("$.components.schemas.OrderDTO.properties.requestHash").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.OrderDTO.properties.idempotencyKey").doesNotExist());
    }

    @Test
    void openApiJsonIsGeneratedWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.info.title").value("WWWJAVA Sports Store API"))
                .andExpect(jsonPath("$.paths['/api/auth/refresh'].post").exists())
                .andExpect(jsonPath("$.paths['/api/auth/resend-register'].post").exists())
                .andExpect(jsonPath("$.paths['/api/users/me'].get").exists())
                .andExpect(jsonPath("$.paths['/api/admin/products'].get").exists())
                .andExpect(jsonPath("$.paths['/api/admin/products/{id}'].get").exists())
                .andExpect(jsonPath("$.paths['/api/admin/products/{id}'].delete").exists())
                .andExpect(jsonPath("$.paths['/api/admin/products/{id}/restore'].post").exists())
                .andExpect(jsonPath("$.paths['/api/coupons/preview'].post").exists())
                .andExpect(jsonPath("$.paths['/api/admin/coupons'].get").exists())
                .andExpect(jsonPath("$.paths['/api/admin/coupons'].post").exists())
                .andExpect(jsonPath("$.paths['/api/admin/coupons/{id}'].put").exists())
                .andExpect(jsonPath("$.paths['/api/admin/coupons/{id}'].delete").exists())
                .andExpect(jsonPath("$.paths['/api/coupons']").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.CouponRequest.properties.dateRangeValid").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.CouponRequest.properties.percentPolicyValid").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/users/{id}']").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.UserDTO.properties.password").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.UserDTO.properties.otp").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/categories/{id}'].put").exists())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"));
    }

    @Test
    void openApiDocumentsSecurityPerOperationAndAllEndpointsHaveSummaries() throws Exception {
        String json = mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        Map<String, Object> root = JsonPath.read(json, "$");
        assertThat(root).doesNotContainKey("security");
        Map<String, Map<String, Map<String, Object>>> paths = JsonPath.read(json, "$.paths");
        paths.forEach((path, methods) -> methods.forEach((method, operation) -> {
            assertThat(operation.get("summary")).as(method + " " + path).isNotNull();
            assertThat((List<?>) operation.get("tags")).as(path + " tags").hasSize(1);
            boolean publicApi = path.startsWith("/api/auth/") && !path.endsWith("/logout")
                    || method.equals("get") && (path.startsWith("/api/products") || path.startsWith("/api/categories")
                    || path.equals("/api/payments/vnpay/ipn") || path.equals("/api/payments/vnpay/return"));
            if (publicApi) assertThat(operation.get("security")).as(path + " public security").isNull();
            else assertThat(operation.get("security")).as(path + " protected security")
                    .isEqualTo(List.of(Map.of("bearerAuth", List.of())));
        }));
    }

    @Test
    void openApiDocumentsRelevantErrorsAndActualSuccessStatuses() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/auth/register'].post.responses['202']").exists())
                .andExpect(jsonPath("$.paths['/api/auth/register'].post.responses['200']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/admin/coupons'].post.responses['201'].content['application/json'].schema['$ref']").exists())
                .andExpect(jsonPath("$.paths['/api/products'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/auth/login'].post.responses['429'].headers['Retry-After']").exists())
                .andExpect(jsonPath("$.paths['/api/coupons/preview'].post.responses['422'].content['application/json'].schema['$ref']").value("#/components/schemas/ApiError"))
                .andExpect(jsonPath("$.paths['/api/coupons/preview'].post.responses['401']").exists())
                .andExpect(jsonPath("$.paths['/api/admin/products/{id}/restore'].post.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/products'].get.responses['422']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/products'].get.responses['401']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/auth/logout'].post.responses['429']").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.ApiError.properties.errors.additionalProperties.type").value("string"))
                .andExpect(jsonPath("$.components.schemas.CouponRequest.properties.usedCount").doesNotExist());
    }

    @Test
    void openApiDocumentsSandboxCheckoutAndPublicProviderContract() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/orders/checkout/vnpay'].post.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/orders/checkout/vnpay'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/orders/checkout/vnpay'].post.responses['200']").exists())
                .andExpect(jsonPath("$.paths['/api/payments/vnpay/ipn'].get.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/payments/vnpay/return'].get.security").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.VnpayIpnResponse.properties.RspCode").exists())
                .andExpect(jsonPath("$.components.schemas.VnpayIpnResponse.properties.Message").exists())
                .andExpect(jsonPath("$.components.schemas.PaymentDTO.properties.merchant").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.PaymentDTO.properties.userId").doesNotExist());
    }

    @Test
    void openApiExpandsCatalogQueryParametersWithoutValidationHelpers() throws Exception {
        String json = mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> parameters = JsonPath.read(json, "$.paths['/api/products'].get.parameters");
        assertThat(parameters).extracting(p -> p.get("name")).containsExactlyInAnyOrder(
                "page", "size", "name", "brand", "categoryId", "subCategoryId", "minPrice", "maxPrice", "sortBy", "direction");
        assertThat(parameters).allSatisfy(p -> assertThat(p.get("in")).isEqualTo("query"));
        List<Map<String, Object>> admin = JsonPath.read(json, "$.paths['/api/admin/products'].get.parameters");
        assertThat(admin).extracting(p -> p.get("name")).contains("status", "includeDeleted");
        Map<String, Object> includeDeleted = admin.stream().filter(p -> p.get("name").equals("includeDeleted"))
                .findFirst().orElseThrow();
        assertThat(((Map<?, ?>) includeDeleted.get("schema")).get("default")).isEqualTo(true);
        List<Map<String, Object>> search = JsonPath.read(json, "$.paths['/api/products/search'].get.parameters");
        assertThat(search.stream().filter(p -> p.get("name").equals("name")).toList()).hasSize(1)
                .allSatisfy(p -> assertThat(p.get("required")).isEqualTo(true));
    }

    @Test
    void openApiPreservesMultipartAndPagedResponseSchemas() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/products'].post.requestBody.content['multipart/form-data']").exists())
                .andExpect(jsonPath("$.paths['/api/products'].post.requestBody.content['multipart/form-data'].schema['$ref']").value("#/components/schemas/ProductCreateRequest"))
                .andExpect(jsonPath("$.components.schemas.ProductCreateRequest.required", org.hamcrest.Matchers.hasItem("images")))
                .andExpect(jsonPath("$.components.schemas.ProductRequest.required", org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("images"))))
                .andExpect(jsonPath("$.components.schemas.ProductCreateRequest.properties.images.minItems").value(1))
                .andExpect(jsonPath("$.paths['/api/products/{id}'].put.requestBody.content['multipart/form-data']").exists())
                .andExpect(jsonPath("$.components.schemas.ProductRequest.properties.images.type").value("array"))
                .andExpect(jsonPath("$.components.schemas.ProductRequest.properties.images.items.type").value("string"))
                .andExpect(jsonPath("$.components.schemas.ProductRequest.properties.images.items.format").value("binary"))
                .andExpect(jsonPath("$.components.schemas.UpdateProfileRequest.properties.avatar.format").value("binary"))
                .andExpect(jsonPath("$.paths['/api/products'].get.responses['200'].content['application/json'].schema['$ref']").exists())
                .andExpect(jsonPath("$.components.schemas.PageResponseProductDTO.properties.content.items['$ref']").value("#/components/schemas/ProductDTO"));
    }

    @Test
    void openApiYamlIsGeneratedWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/v3/api-docs.yaml"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("WWWJAVA Sports Store API")))
                .andExpect(content().string(containsString("/api/auth/refresh:")));
    }

    @Test
    void openApiDocumentsAllCartRoutesAndNoClientOwnerOrPrice() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/cart'].get.security[0].bearerAuth").exists())
                .andExpect(jsonPath("$.paths['/api/cart'].delete").exists())
                .andExpect(jsonPath("$.paths['/api/cart/items'].post.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/cart/items/{productId}'].put").exists())
                .andExpect(jsonPath("$.paths['/api/cart/items/{productId}'].delete").exists())
                .andExpect(jsonPath("$.components.schemas.AddCartItemRequest.properties.quantity.maximum").value(999))
                .andExpect(jsonPath("$.components.schemas.AddCartItemRequest.properties.userId").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.AddCartItemRequest.properties.price").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.CartDTO.properties.itemsTotal.type", org.hamcrest.Matchers.containsInAnyOrder("number", "null")))
                .andExpect(jsonPath("$.components.schemas.CartItemDTO.properties.unitPrice.type", org.hamcrest.Matchers.containsInAnyOrder("number", "null")))
                .andExpect(jsonPath("$.components.schemas.CartItemDTO.properties.stockQuantity.type", org.hamcrest.Matchers.containsInAnyOrder("integer", "null")));
    }

    @Test
    void swaggerEntryPointRedirectsWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/swagger-ui/index.html"));
    }

    @Test
    void swaggerUiHtmlIsServedWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("Swagger UI")));
    }

    @Test
    void swaggerUiInitializerUsesApplicationConfiguration() throws Exception {
        mockMvc.perform(get("/swagger-ui/swagger-initializer.js"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/v3/api-docs/swagger-config")));
    }

    @Test
    void swaggerConfigurationPointsToApplicationDocs() throws Exception {
        mockMvc.perform(get("/v3/api-docs/swagger-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("/v3/api-docs"));
    }

}
