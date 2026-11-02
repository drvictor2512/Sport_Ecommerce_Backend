package backend.controller;

import backend.configure.JwtAuthenticationFilter;
import backend.configure.SecurityConfig;
import backend.configure.SecurityErrorHandler;
import backend.dto.category.CategoryRequest;
import backend.dto.category.SubCategoryRequest;
import backend.dto.coupon.CouponRequest;
import backend.dto.coupon.CouponPreviewDTO;
import backend.dto.coupon.CouponPreviewRequest;
import backend.dto.product.ProductRequest;
import backend.dto.product.ProductDTO;
import backend.dto.product.ProductSearchRequest;
import backend.dto.common.PageResponse;
import backend.dto.user.UpdateProfileRequest;
import backend.exception.GlobalExceptionHandler;
import backend.exception.OtpRateLimitException;
import backend.exception.OtpDeliveryException;
import backend.exception.ResourceConflictException;
import backend.exception.ResourceNotFoundException;
import backend.exception.CouponNotApplicableException;
import backend.model.CouponDiscountType;
import backend.service.AuthService;
import backend.service.CategoryService;
import backend.service.CouponService;
import backend.service.JwtService;
import backend.service.ProductService;
import backend.service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

@WebMvcTest(properties = {
        "app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256",
        "app.jwt.expiration-ms=60000", "app.jwt.refresh-expiration-ms=3600000",
        "app.cors.allowed-origins=http://localhost:3000",
        "debug=false", "logging.level.root=WARN"
})
@ContextConfiguration(classes = {
        ProductController.class, CategoryController.class, CouponController.class, AdminCouponController.class, UserController.class,
        AuthController.class, SecurityConfig.class, SecurityErrorHandler.class, JwtAuthenticationFilter.class, JwtService.class,
        GlobalExceptionHandler.class
})
class InputValidationTest {
    @Test
    void wrongPublicHttpMethodReturns405AndAllowInsteadOf500() throws Exception {
        mockMvc.perform(get("/api/auth/login")).andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", org.hamcrest.Matchers.containsString("POST")))
                .andExpect(jsonPath("$.statusCode").value(405));
    }

    @Test
    void authenticatedWrongMethodReturns405ButAnonymousStillGets401() throws Exception {
        mockMvc.perform(post("/api/users/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/users/me").with(user("user-id").roles("USER")))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", org.hamcrest.Matchers.containsString("GET")))
                .andExpect(jsonPath("$.statusCode").value(405));
    }

    @Test
    void validationErrorsHaveStructuredFieldsAndNeverContainRejectedPassword() throws Exception {
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"invalid\",\"password\":\"secret\",\"confirmPassword\":\"different\",\"fullName\":\"Student\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).doesNotContain("secret", "different"));
        verifyNoInteractions(otpRequestService);
    }

    @Test
    void multibytePasswordBeyondBcryptLimitIsRejectedBeforeQueueSubmission() throws Exception {
        String password = "ạ".repeat(25);
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"student@example.com\",\"password\":\"" + password + "\",\"confirmPassword\":\"" + password + "\",\"fullName\":\"Student\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.password").exists());
        verifyNoInteractions(otpRequestService);
    }
    private static final String COUPON = """
            {"code":"SALE10","discountType":"FIXED","discountValue":100,
             "minOrderAmount":0,"maxDiscountAmount":200,
             "startDate":"2026-10-01T00:00:00","endDate":"2026-10-31T00:00:00",
             "usageLimit":10,"status":"ACTIVE"}
            """;

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private ProductService productService;
    @MockitoBean
    private CategoryService categoryService;
    @MockitoBean
    private CouponService couponService;
    @MockitoBean
    private UserService userService;
    @MockitoBean
    private AuthService authService;
    @MockitoBean private backend.service.OtpRequestService otpRequestService;
    @MockitoBean private backend.service.TokenSessionService tokenSessionService;

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/categories/missing-id", "/api/products/missing-id",
            "/api/products/category/missing-id", "/api/products/subcategory/missing-id"
    })
    void missingCatalogReadsReturn404WithoutJwt(String path) throws Exception {
        var missing = new ResourceNotFoundException("Không tìm thấy tài nguyên");
        switch (path) {
            case "/api/categories/missing-id" -> doThrow(missing).when(categoryService).getCategoryById("missing-id");
            case "/api/products/missing-id" -> doThrow(missing).when(productService).getProductById("missing-id");
            case "/api/products/category/missing-id" -> doThrow(missing).when(productService).getProductsByCategory(eq("missing-id"), any(backend.dto.product.ProductSearchRequest.class));
            case "/api/products/subcategory/missing-id" -> doThrow(missing).when(productService).getProductsBySubCategory(eq("missing-id"), any(backend.dto.product.ProductSearchRequest.class));
            default -> throw new AssertionError("Unexpected path: " + path);
        }

        mockMvc.perform(get(path))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(404))
                .andExpect(jsonPath("$.message").value("Không tìm thấy tài nguyên"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @ParameterizedTest
    @MethodSource("missingCatalogWrites")
    void missingCatalogWriteTargetsReturn404ForAdmin(HttpMethod method, String path, String body) throws Exception {
        var missing = new ResourceNotFoundException("Không tìm thấy tài nguyên");
        switch (path) {
            case "/api/categories/missing-id" -> {
                if (method == HttpMethod.PUT) {
                    doThrow(missing).when(categoryService).updateCategory(eq("missing-id"), any(CategoryRequest.class));
                } else {
                    doThrow(missing).when(categoryService).deleteCategory("missing-id");
                }
            }
            case "/api/admin/coupons/missing-id" -> {
                if (method == HttpMethod.PUT) {
                    doThrow(missing).when(couponService).updateCoupon(eq("missing-id"), any(CouponRequest.class), eq("admin-id"));
                } else {
                    doThrow(missing).when(couponService).deleteCoupon("missing-id", "admin-id");
                }
            }
            case "/api/products/missing-id" -> doThrow(missing).when(productService).deleteProduct("missing-id", "admin-id");
            case "/api/categories/missing-id/subcategories" -> doThrow(missing).when(categoryService)
                    .createSubCategory(eq("missing-id"), any(SubCategoryRequest.class));
            case "/api/categories/category-id/subcategories/missing-id" -> {
                if (method == HttpMethod.PUT) {
                    doThrow(missing).when(categoryService).updateSubCategory(eq("category-id"), eq("missing-id"),
                            any(SubCategoryRequest.class));
                } else {
                    doThrow(missing).when(categoryService).deleteSubCategory("category-id", "missing-id");
                }
            }
            default -> throw new AssertionError("Unexpected path: " + path);
        }

        mockMvc.perform(request(method, path).with(user("admin-id").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(404))
                .andExpect(jsonPath("$.message").value("Không tìm thấy tài nguyên"));
    }

    static Stream<Arguments> missingCatalogWrites() {
        return Stream.of(
                Arguments.of(HttpMethod.PUT, "/api/categories/missing-id", "{\"name\":\"Sports\"}"),
                Arguments.of(HttpMethod.DELETE, "/api/categories/missing-id", ""),
                Arguments.of(HttpMethod.PUT, "/api/admin/coupons/missing-id", COUPON),
                Arguments.of(HttpMethod.DELETE, "/api/admin/coupons/missing-id", ""),
                Arguments.of(HttpMethod.DELETE, "/api/products/missing-id", ""),
                Arguments.of(HttpMethod.POST, "/api/categories/missing-id/subcategories", "{\"name\":\"Tennis\"}"),
                Arguments.of(HttpMethod.PUT, "/api/categories/category-id/subcategories/missing-id", "{\"name\":\"Tennis\"}"),
                Arguments.of(HttpMethod.DELETE, "/api/categories/category-id/subcategories/missing-id", ""));
    }

    @Test
    void missingProductUpdateReturns404ForValidMultipartRequest() throws Exception {
        doThrow(new ResourceNotFoundException("Không tìm thấy sản phẩm"))
                .when(productService).updateProduct(eq("product-id"), any(ProductRequest.class), eq("admin-id"));

        mockMvc.perform(validProduct(HttpMethod.PUT).with(user("admin-id").roles("ADMIN")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(404))
                .andExpect(jsonPath("$.message").value("Không tìm thấy sản phẩm"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT"})
    void invalidProductReferenceInBodyStillReturns400(String method) throws Exception {
        var invalid = new IllegalArgumentException("Danh mục con không tồn tại");
        if (method.equals("POST")) {
            doThrow(invalid).when(productService).createProduct(any(ProductRequest.class), eq("admin-id"));
        } else {
            doThrow(invalid).when(productService).updateProduct(eq("product-id"), any(ProductRequest.class), eq("admin-id"));
        }

        mockMvc.perform(validProduct(HttpMethod.valueOf(method)).file(image("images"))
                        .with(user("admin-id").roles("ADMIN")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(400))
                .andExpect(jsonPath("$.message").value("Danh mục con không tồn tại"));
    }

    @Test
    void invalidSubcategoryIdInCategoryPayloadStillReturns400() throws Exception {
        doThrow(new IllegalArgumentException("Danh mục con không thuộc danh mục này"))
                .when(categoryService).updateCategory(eq("category-id"), any(CategoryRequest.class));

        mockMvc.perform(request(HttpMethod.PUT, "/api/categories/category-id")
                        .with(user("admin-id").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Sports\",\"subCategories\":[{\"id\":\"foreign-id\",\"name\":\"Tennis\"}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/categories/missing-id", "/api/products/missing-id", "/api/admin/coupons/missing-id"})
    void protectedWritesDoNotRevealMissingTargetsBeforeAuthorization(String path) throws Exception {
        mockMvc.perform(request(HttpMethod.DELETE, path))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.statusCode").value(401));
        mockMvc.perform(request(HttpMethod.DELETE, path).with(user("user-id").roles("USER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.statusCode").value(403));

        verifyNoInteractions(categoryService, productService, couponService);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/categories", "/api/products", "/api/products/search?name=unknown",
            "/api/products/category/category-id", "/api/products/subcategory/sub-id"
    })
    void emptyListsReturn200WithTheDocumentedResponseShape(String path) throws Exception {
        boolean pagedProductList = path.startsWith("/api/products");
        if (pagedProductList) {
            var emptyPage = new PageResponse<ProductDTO>(List.of(), 0, 20, 0, 0, true, true);
            if (path.contains("/search")) {
                when(productService.searchProducts(any(ProductSearchRequest.class))).thenReturn(emptyPage);
            } else if (path.contains("/category/")) {
                when(productService.getProductsByCategory(eq("category-id"), any(ProductSearchRequest.class))).thenReturn(emptyPage);
            } else if (path.contains("/subcategory/")) {
                when(productService.getProductsBySubCategory(eq("sub-id"), any(ProductSearchRequest.class))).thenReturn(emptyPage);
            } else {
                when(productService.getAllProducts(any(ProductSearchRequest.class))).thenReturn(emptyPage);
            }
        }
        var result = mockMvc.perform(get(path)).andExpect(status().isOk());
        result.andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.statusCode").value(200));
        String listPath = pagedProductList ? "$.data.content" : "$.data";
        result.andExpect(jsonPath(listPath).isArray()).andExpect(jsonPath(listPath).isEmpty());
        if (pagedProductList) {
            result.andExpect(jsonPath("$.data.totalElements").value(0))
                    .andExpect(jsonPath("$.data.page").value(0)).andExpect(jsonPath("$.data.size").value(20));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/products/no-such/extra/path", "/api/categories/no-such/extra/path"})
    void unknownPublicGetEndpointsReturnJson404InsteadOf500(String path) throws Exception {
        mockMvc.perform(get(path))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(404))
                .andExpect(jsonPath("$.message").value("Không tìm thấy tài nguyên hoặc endpoint"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                        .doesNotContain(path));

        verifyNoInteractions(categoryService, productService, couponService);
    }

    @ParameterizedTest
    @MethodSource("invalidCategories")
    void invalidCategoryDoesNotReachService(HttpMethod method, String path, String body) throws Exception {
        expectBadJsonRequest(method, path, body);
        verifyNoInteractions(categoryService);
    }

    static Stream<Arguments> invalidCategories() {
        String[] bodies = {
                "{}", "{\"name\":\"   \"}",
                "{\"name\":\"Sports\",\"subCategories\":[{}]}",
                "{\"name\":\"Sports\",\"subCategories\":[null]}",
                "{\"name\":\"Sports\",\"subCategories\":[{\"name\":\" \"}]}",
                "{\"name\":\"Sports\",\"subCategories\":\"not-a-list\"}"
        };
        return Arrays.stream(bodies).flatMap(body -> Stream.of(
                Arguments.of(HttpMethod.POST, "/api/categories", body),
                Arguments.of(HttpMethod.PUT, "/api/categories/category-id", body)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"name\":\"Sports\"}", "{\"name\":\"Sports\",\"subCategories\":null}",
            "{\"name\":\"Sports\",\"subCategories\":[]}",
            "{\"name\":\"Sports\",\"subCategories\":[{\"id\":\"sub-id\",\"name\":\"Tennis\"}]}"})
    void validCategoryUpdatePreservesSupportedListShapes(String body) throws Exception {
        mockMvc.perform(request(HttpMethod.PUT, "/api/categories/category-id")
                        .with(user("admin-id").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        verify(categoryService).updateCategory(eq("category-id"), any(CategoryRequest.class));
    }

    @Test
    void validCategoryCreationReachesService() throws Exception {
        mockMvc.perform(post("/api/categories").with(user("admin-id").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Sports\",\"subCategories\":[{\"name\":\"Tennis\"}]}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.statusCode").value(201));
        verify(categoryService).createCategory(any(CategoryRequest.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"name\":\"\"}", "{\"name\":\"   \"}"})
    void standaloneSubcategoryValidationAppliesToCreateAndUpdate(String body) throws Exception {
        expectBadJsonRequest(HttpMethod.POST, "/api/categories/category-id/subcategories", body);
        expectBadJsonRequest(HttpMethod.PUT, "/api/categories/category-id/subcategories/sub-id", body);
        verifyNoInteractions(categoryService);
    }

    @Test
    void validSubcategoryUpdateReachesService() throws Exception {
        mockMvc.perform(request(HttpMethod.PUT, "/api/categories/category-id/subcategories/sub-id")
                        .with(user("admin-id").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Tennis\"}"))
                .andExpect(status().isOk());
        verify(categoryService).updateSubCategory(eq("category-id"), eq("sub-id"), any(SubCategoryRequest.class));
    }

    @ParameterizedTest
    @MethodSource("invalidCoupons")
    void invalidCouponDoesNotReachService(HttpMethod method, String path, String body) throws Exception {
        expectBadJsonRequest(method, path, body);
        verifyNoInteractions(couponService);
    }

    static Stream<Arguments> invalidCoupons() {
        String[] bodies = {
                "{}", COUPON.replace("\"SALE10\"", "\" \""),
                COUPON.replace("\"FIXED\"", "\"\""),
                COUPON.replace("\"discountValue\":100", "\"discountValue\":null"),
                COUPON.replace("\"discountValue\":100", "\"discountValue\":0"),
                COUPON.replace("\"discountValue\":100", "\"discountValue\":-1"),
                COUPON.replace("\"minOrderAmount\":0", "\"minOrderAmount\":-1"),
                COUPON.replace("\"maxDiscountAmount\":200", "\"maxDiscountAmount\":0"),
                COUPON.replace("\"2026-10-01T00:00:00\"", "null"),
                COUPON.replace("\"2026-10-31T00:00:00\"", "null"),
                COUPON.replace("2026-10-01T00:00:00", "2026-11-01T00:00:00"),
                COUPON.replace("2026-10-01T00:00:00", "invalid-date"),
                COUPON.replace("\"usageLimit\":10", "\"usageLimit\":null"),
                COUPON.replace("\"usageLimit\":10", "\"usageLimit\":-1"),
                COUPON.replace("\"usageLimit\":10", "\"usageLimit\":\"abc\""),
                COUPON.replace("\"ACTIVE\"", "\" \"")
        };
        return Arrays.stream(bodies).flatMap(body -> Stream.of(
                Arguments.of(HttpMethod.POST, "/api/admin/coupons", body),
                Arguments.of(HttpMethod.PUT, "/api/admin/coupons/coupon-id", body)));
    }

    @Test
    void validCouponAndOptionalAmountsReachService() throws Exception {
        String body = COUPON.replace("\"minOrderAmount\":0", "\"minOrderAmount\":null")
                .replace("\"maxDiscountAmount\":200", "\"maxDiscountAmount\":null")
                .replace("\"usageLimit\":10", "\"usageLimit\":0");
        mockMvc.perform(post("/api/admin/coupons").with(user("admin-id").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.statusCode").value(201));
        mockMvc.perform(request(HttpMethod.PUT, "/api/admin/coupons/coupon-id")
                        .with(user("admin-id").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(COUPON))
                .andExpect(status().isOk());
        verify(couponService).createCoupon(any(CouponRequest.class), eq("admin-id"));
        verify(couponService).updateCoupon(eq("coupon-id"), any(CouponRequest.class), eq("admin-id"));
    }

    @Test
    void couponPreviewRequiresAuthenticationBeforeCallingService() throws Exception {
        mockMvc.perform(post("/api/coupons/preview").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"SALE10\",\"orderAmount\":100}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.statusCode").value(401));
        verifyNoInteractions(couponService);
    }

    @Test
    void authenticatedCouponPreviewReturnsServerCalculation() throws Exception {
        when(couponService.preview(any(CouponPreviewRequest.class))).thenReturn(new CouponPreviewDTO(
                "SALE10", CouponDiscountType.PERCENT, new BigDecimal("200.0000"),
                new BigDecimal("20.0000"), new BigDecimal("180.0000")));

        mockMvc.perform(post("/api/coupons/preview").with(user("user-id").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\" sale10 \",\"orderAmount\":200}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("SALE10"))
                .andExpect(jsonPath("$.data.discountType").value("PERCENT"))
                .andExpect(jsonPath("$.data.discountAmount").value(20))
                .andExpect(jsonPath("$.data.payableAmount").value(180));
        verify(couponService).preview(any(CouponPreviewRequest.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"code\":\" \",\"orderAmount\":100}",
            "{\"code\":\"SALE10\",\"orderAmount\":0}",
            "{\"code\":\"SALE10\",\"orderAmount\":\"invalid\"}"})
    void invalidCouponPreviewDoesNotReachService(String body) throws Exception {
        mockMvc.perform(post("/api/coupons/preview").with(user("user-id").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400));
        verifyNoInteractions(couponService);
    }

    @Test
    void unusableCouponPreviewReturns422() throws Exception {
        doThrow(new CouponNotApplicableException("Mã giảm giá không hợp lệ hoặc không còn áp dụng"))
                .when(couponService).preview(any(CouponPreviewRequest.class));

        mockMvc.perform(post("/api/coupons/preview").with(user("user-id").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"EXPIRED\",\"orderAmount\":100}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.statusCode").value(422));
    }

    @Test
    void couponManagementNamespaceIsAdminOnly() throws Exception {
        mockMvc.perform(get("/api/admin/coupons")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/coupons").with(user("user-id").roles("USER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/coupons").with(user("admin-id").roles("ADMIN")))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT"})
    void duplicateCategoryCreateAndUpdateReturn409(String method) throws Exception {
        var conflict = new ResourceConflictException("Tên danh mục đã tồn tại");
        String path;
        if (method.equals("POST")) {
            doThrow(conflict).when(categoryService).createCategory(any(CategoryRequest.class));
            path = "/api/categories";
        } else {
            doThrow(conflict).when(categoryService).updateCategory(eq("category-id"), any(CategoryRequest.class));
            path = "/api/categories/category-id";
        }

        mockMvc.perform(request(HttpMethod.valueOf(method), path).with(user("admin-id").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Sports\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(409))
                .andExpect(jsonPath("$.message").value("Tên danh mục đã tồn tại"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT"})
    void duplicateCouponCreateAndUpdateReturn409(String method) throws Exception {
        var conflict = new ResourceConflictException("Mã giảm giá đã tồn tại");
        String path;
        if (method.equals("POST")) {
            doThrow(conflict).when(couponService).createCoupon(any(CouponRequest.class), eq("admin-id"));
            path = "/api/admin/coupons";
        } else {
            doThrow(conflict).when(couponService).updateCoupon(eq("coupon-id"), any(CouponRequest.class), eq("admin-id"));
            path = "/api/admin/coupons/coupon-id";
        }

        mockMvc.perform(request(HttpMethod.valueOf(method), path).with(user("admin-id").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(COUPON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(409))
                .andExpect(jsonPath("$.message").value("Mã giảm giá đã tồn tại"));
    }

    @Test
    void ambiguousLegacyCouponLookupReturns409ForAdmin() throws Exception {
        doThrow(new ResourceConflictException("Có nhiều mã giảm giá trùng code. Vui lòng liên hệ quản trị viên"))
                .when(couponService).getCouponByCode("SALE10");

        mockMvc.perform(get("/api/admin/coupons/code/SALE10").with(user("admin-id").roles("ADMIN")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(409));
        verify(couponService).getCouponByCode("SALE10");
    }

    @Test
    void databaseDuplicateKeyReturnsGeneric409FromMvcAdvice() throws Exception {
        doThrow(new DuplicateKeyException("E11000 secret-database.coupons code-private-value"))
                .when(couponService).createCoupon(any(CouponRequest.class), eq("admin-id"));

        mockMvc.perform(post("/api/admin/coupons").with(user("admin-id").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(COUPON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(409))
                .andExpect(jsonPath("$.message").value("Dữ liệu đã tồn tại hoặc bị trùng. Vui lòng kiểm tra lại"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                        .doesNotContain("E11000", "secret-database", "code-private-value"));
    }

    @ParameterizedTest
    @MethodSource("invalidProductFields")
    void invalidProductFieldsBlockCreateAndUpdate(String field, String value) throws Exception {
        for (HttpMethod method : new HttpMethod[]{HttpMethod.POST, HttpMethod.PUT}) {
            var builder = validProduct(method).file(image("images"));
            if (value == null) {
                builder.with(req -> { req.removeParameter(field); return req; });
            } else {
                builder.with(req -> { req.setParameter(field, value); return req; });
            }
            mockMvc.perform(builder.with(user("admin-id").roles("ADMIN")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.statusCode").value(400));
        }
        verifyNoInteractions(productService);
    }

    static Stream<Arguments> invalidProductFields() {
        return Stream.of(
                Arguments.of("subCategoryId", " "), Arguments.of("name", " "),
                Arguments.of("price", null), Arguments.of("price", "0"),
                Arguments.of("price", "-1"), Arguments.of("price", "abc"),
                Arguments.of("stockQuantity", null), Arguments.of("stockQuantity", "-1"),
                Arguments.of("stockQuantity", "1.5"), Arguments.of("stockQuantity", "abc"),
                Arguments.of("status", null), Arguments.of("status", "UNKNOWN")
        );
    }

    @Test
    void createRequiresImageWhileUpdateCanOmitImages() throws Exception {
        mockMvc.perform(validProduct(HttpMethod.POST).with(user("admin-id").roles("ADMIN")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400));
        verifyNoInteractions(productService);

        mockMvc.perform(validProduct(HttpMethod.PUT).with(user("admin-id").roles("ADMIN")))
                .andExpect(status().isOk());
        verify(productService).updateProduct(eq("product-id"), any(ProductRequest.class), eq("admin-id"));
    }

    @Test
    void createWithImageAndZeroStockReachesService() throws Exception {
        mockMvc.perform(validProduct(HttpMethod.POST).file(image("images"))
                        .with(user("admin-id").roles("ADMIN")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.statusCode").value(201));
        verify(productService).createProduct(argThat(req -> req.getStockQuantity() == 0
                && req.getPrice().intValueExact() == 100000 && req.getImages().size() == 1), eq("admin-id"));
    }

    @Test
    void productUpdateWithNewImageReachesService() throws Exception {
        mockMvc.perform(validProduct(HttpMethod.PUT).file(image("images"))
                        .with(user("admin-id").roles("ADMIN")))
                .andExpect(status().isOk());
        verify(productService).updateProduct(eq("product-id"), argThat(req -> req.getImages().size() == 1), eq("admin-id"));
    }

    @Test
    void emptyImagesAreRejectedBeforeAnyServiceCall() throws Exception {
        MockMultipartFile empty = new MockMultipartFile("images", "empty.png", "image/png", new byte[0]);
        for (HttpMethod method : new HttpMethod[]{HttpMethod.POST, HttpMethod.PUT}) {
            mockMvc.perform(validProduct(method).file(image("images")).file(empty)
                            .with(user("admin-id").roles("ADMIN")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.statusCode").value(400));
        }
        verifyNoInteractions(productService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t"})
    void blankProfileNameIsRejected(String name) throws Exception {
        mockMvc.perform(multipart(HttpMethod.PUT, "/api/users/profile").param("fullName", name)
                        .with(user("user-id").roles("USER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400));
        verifyNoInteractions(userService);
    }

    @Test
    void missingProfileNameIsRejected() throws Exception {
        mockMvc.perform(multipart(HttpMethod.PUT, "/api/users/profile")
                        .with(user("user-id").roles("USER")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(userService);
    }

    @Test
    void optionalAvatarCanBeOmittedButNotUploadedEmpty() throws Exception {
        mockMvc.perform(multipart(HttpMethod.PUT, "/api/users/profile").param("fullName", "Student")
                        .file(new MockMultipartFile("avatar", "empty.png", "image/png", new byte[0]))
                        .with(user("user-id").roles("USER")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(userService);

        mockMvc.perform(multipart(HttpMethod.PUT, "/api/users/profile").param("fullName", "Student")
                        .with(user("user-id").roles("USER")))
                .andExpect(status().isOk());
        verify(userService).updateProfile(eq("user-id"), any(UpdateProfileRequest.class));
    }

    @Test
    void profileWithAvatarReachesService() throws Exception {
        mockMvc.perform(multipart(HttpMethod.PUT, "/api/users/profile").param("fullName", "Student")
                        .file(image("avatar")).with(user("user-id").roles("USER")))
                .andExpect(status().isOk());
        verify(userService).updateProfile(eq("user-id"), any(UpdateProfileRequest.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"12345", "1234567", "abcdef", "12 456"})
    void malformedOtpBlocksVerificationAndReset(String otp) throws Exception {
        String verifyBody = "{\"email\":\"user@example.com\",\"otp\":\"" + otp + "\"}";
        String resetBody = "{\"email\":\"user@example.com\",\"otp\":\"" + otp
                + "\",\"newPassword\":\"new-password\",\"confirmPassword\":\"new-password\"}";
        expectBadJsonRequest(HttpMethod.POST, "/api/auth/verify-register", verifyBody);
        expectBadJsonRequest(HttpMethod.POST, "/api/auth/reset-password", resetBody);
        verifyNoInteractions(userService);
    }

    @Test
    void malformedEmailBlocksVerificationAndReset() throws Exception {
        expectBadJsonRequest(HttpMethod.POST, "/api/auth/verify-register",
                "{\"email\":\"not-email\",\"otp\":\"123456\"}");
        expectBadJsonRequest(HttpMethod.POST, "/api/auth/reset-password",
                "{\"email\":\"not-email\",\"otp\":\"123456\",\"newPassword\":\"new-password\",\"confirmPassword\":\"new-password\"}");
        verifyNoInteractions(userService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"000000", "000001", "012345"})
    void sixDigitOtpWithLeadingZerosReachesService(String otp) throws Exception {
        mockMvc.perform(post("/api/auth/verify-register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\",\"otp\":\"" + otp + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\",\"otp\":\"" + otp
                                + "\",\"newPassword\":\"new-password\",\"confirmPassword\":\"new-password\"}"))
                .andExpect(status().isOk());
        verify(userService).verifyRegister("user@example.com", otp);
        verify(userService).resetPassword("user@example.com", otp, "new-password", "new-password");
    }

    @Test
    void invalidRequestReportsFieldNameWithoutReachingService() throws Exception {
        mockMvc.perform(post("/api/categories").with(user("admin-id").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                        .contains("name"));
        verifyNoInteractions(categoryService);
    }

    @Test
    void productJsonBodyReturnsUnsupportedMediaTypeInsteadOfServerError() throws Exception {
        mockMvc.perform(post("/api/products").with(user("admin-id").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(415));
        verifyNoInteractions(productService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{", "", "null"})
    void malformedOrMissingJsonBodyReturnsBadRequest(String body) throws Exception {
        expectBadJsonRequest(HttpMethod.POST, "/api/categories", body);
        verifyNoInteractions(categoryService);
    }

    @Test
    void missingSearchParameterReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/products/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400));
        verifyNoInteractions(productService);
    }

    @Test
    void validationDoesNotRelaxAdminAuthorization() throws Exception {
        mockMvc.perform(post("/api/categories").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/categories").with(user("user-id").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(categoryService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"email\":null}", "{\"email\":\"\"}", "{\"email\":\"   \"}",
            "{\"email\":\"not-an-email\"}", "{", "null", ""})
    void invalidResendRequestIsRejectedWithoutJwtOrServiceCall(String body) throws Exception {
        mockMvc.perform(post("/api/auth/resend-register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false));
        verifyNoInteractions(userService);
    }

    @Test
    void validResendRequestIsPublicAndReachesService() throws Exception {
        mockMvc.perform(post("/api/auth/resend-register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\"}"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.success").value(true));
        verify(otpRequestService).resend("user@example.com");
    }

    @Test
    void rateLimitReturns429AndRetryAfterInJsonResponse() throws Exception {
        doThrow(new OtpRateLimitException("Đã vượt giới hạn gửi OTP", 37))
                .when(userService).verifyRegister("user@example.com", "123456");
        mockMvc.perform(post("/api/auth/verify-register").contentType(MediaType.APPLICATION_JSON)
                        .header("Origin", "http://localhost:3000")
                        .content("{\"email\":\"user@example.com\",\"otp\":\"123456\"}"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "37"))
                .andExpect(header().string("Access-Control-Expose-Headers", "Retry-After, Allow"))
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
                .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.statusCode").value(429));
    }

    @Test
    void fullEmailQueueReturns503WithoutExposingInternalDetails() throws Exception {
        doThrow(new org.springframework.core.task.TaskRejectedException("secret-upstream-response"))
                .when(otpRequestService).resend("user@example.com");
        mockMvc.perform(post("/api/auth/resend-register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\"}"))
                .andExpect(status().isServiceUnavailable()).andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.statusCode").value(503))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                        .doesNotContain("secret-upstream-response"));
    }

    private void expectBadJsonRequest(HttpMethod method, String path, String body) throws Exception {
        mockMvc.perform(request(method, path).with(user("admin-id").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(400));
    }

    private MockMultipartHttpServletRequestBuilder validProduct(HttpMethod method) {
        return multipart(method, method == HttpMethod.POST ? "/api/products" : "/api/products/product-id")
                .param("subCategoryId", "sub-id").param("name", "Racket")
                .param("price", "100000").param("stockQuantity", "0").param("status", "ACTIVE");
    }

    private MockMultipartFile image(String field) {
        return new MockMultipartFile(field, "test.png", "image/png", "nonempty-file".getBytes(StandardCharsets.UTF_8));
    }
}
