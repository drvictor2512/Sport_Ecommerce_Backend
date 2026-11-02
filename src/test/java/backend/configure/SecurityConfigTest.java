package backend.configure;

import backend.controller.AuthController;
import backend.controller.CategoryController;
import backend.controller.UserController;
import backend.dto.category.SubCategoryRequest;
import backend.dto.user.TokenResponse;
import backend.exception.GlobalExceptionHandler;
import backend.model.User;
import backend.model.UserEnum;
import backend.seed.ProductSeedController;
import backend.seed.ProductSeedService;
import backend.service.AuthService;
import backend.service.CategoryService;
import backend.service.JwtService;
import backend.service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

@WebMvcTest(properties = {
        "app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256",
        "app.jwt.expiration-ms=60000",
        "app.jwt.refresh-expiration-ms=3600000",
        "app.cors.allowed-origins=http://localhost:3000, http://localhost:5173",
        "debug=false",
        "logging.level.root=WARN"
})
@ContextConfiguration(classes = {
        SecurityConfig.class, SecurityErrorHandler.class, JwtAuthenticationFilter.class, JwtService.class, GlobalExceptionHandler.class,
        AuthController.class, CategoryController.class, ProductSeedController.class, UserController.class
})
class SecurityConfigTest {
    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JwtService jwtService;
    @MockitoBean
    private UserService userService;
    @MockitoBean
    private AuthService authService;
    @MockitoBean
    private CategoryService categoryService;
    @MockitoBean
    private ProductSeedService productSeedService;
    @MockitoBean private backend.service.OtpRequestService otpRequestService;
    @MockitoBean private backend.service.TokenSessionService tokenSessionService;

    @org.junit.jupiter.api.BeforeEach
    void currentAccountLookup() {
        when(tokenSessionService.currentAccount(any())).thenAnswer(invocation -> {
            io.jsonwebtoken.Claims claims = invocation.getArgument(0);
            return User.builder().id(claims.getSubject()).role(UserEnum.valueOf(claims.get("role", String.class)))
                    .status(backend.model.UserStatus.ACTIVE).build();
        });
    }

    @Test
    void registrationCanBeVerifiedWithoutToken() throws Exception {
        mockMvc.perform(post("/api/auth/verify-register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"user@example.com","otp":"123456"}
                                """))
                .andExpect(status().isOk());

        verify(userService).verifyRegister("user@example.com", "123456");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/categories/category-id/subcategories", "/api/seed/products"})
    void anonymousUserCannotWriteAdminData(String path) throws Exception {
        mockMvc.perform(post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Tennis\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(401))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));

        verifyNoInteractions(categoryService, productSeedService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/categories/category-id/subcategories", "/api/seed/products"})
    void regularUserCannotWriteAdminData(String path) throws Exception {
        mockMvc.perform(post(path)
                        .header("Authorization", "Bearer " + accessToken(UserEnum.USER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Tennis\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(403));

        verifyNoInteractions(categoryService, productSeedService);
    }

    @Test
    void adminCanCreateSubcategory() throws Exception {
        mockMvc.perform(post("/api/categories/category-id/subcategories")
                        .header("Authorization", "Bearer " + accessToken(UserEnum.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Tennis\"}"))
                .andExpect(status().isCreated());

        verify(categoryService).createSubCategory(eq("category-id"), any(SubCategoryRequest.class));
    }

    @Test
    void adminCanSeedProducts() throws Exception {
        mockMvc.perform(post("/api/seed/products")
                        .header("Authorization", "Bearer " + accessToken(UserEnum.ADMIN)))
                .andExpect(status().isOk());

        verify(productSeedService).seedProducts("user-id");
    }

    @Test
    void categoryListRemainsPublic() throws Exception {
        mockMvc.perform(get("/api/categories"))
                .andExpect(status().isOk());

        verify(categoryService).getAllCategories();
    }

    @Test
    void accessTokenCanAuthenticateUserEndpoint() throws Exception {
        mockMvc.perform(put("/api/users/password")
                        .header("Authorization", "Bearer " + accessToken(UserEnum.USER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"oldPassword":"old-password","newPassword":"new-password","confirmPassword":"new-password"}
                                """))
                .andExpect(status().isOk());

        verify(userService).changePassword("user-id", "old-password", "new-password", "new-password");
    }

    @Test
    void refreshTokenCannotAuthenticateUserEndpoint() throws Exception {
        String refreshToken = jwtService.generateRefreshToken(tokenUser(UserEnum.USER));

        mockMvc.perform(put("/api/users/password")
                        .header("Authorization", "Bearer " + refreshToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"oldPassword":"old-password","newPassword":"new-password","confirmPassword":"new-password"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.statusCode").value(401));

        verifyNoInteractions(userService);
    }

    @Test
    void refreshTokenCannotSeedProducts() throws Exception {
        String refreshToken = jwtService.generateRefreshToken(tokenUser(UserEnum.ADMIN));

        mockMvc.perform(post("/api/seed/products")
                        .header("Authorization", "Bearer " + refreshToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.statusCode").value(401));

        verifyNoInteractions(productSeedService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"invalid-token", ""})
    void malformedBearerTokenDoesNotCauseServerError(String token) throws Exception {
        mockMvc.perform(put("/api/users/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(401));

        verifyNoInteractions(userService);
    }

    @Test
    void refreshEndpointDoesNotRequireAccessToken() throws Exception {
        when(authService.refreshToken("refresh-token"))
                .thenReturn(new TokenResponse("new-access-token", "refresh-token"));

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"refresh-token\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").value("new-access-token"))
                .andExpect(jsonPath("$.data.refreshToken").value("refresh-token"));

        verify(authService).refreshToken("refresh-token");
    }

    @Test
    void rejectedRefreshTokenReturnsUnauthorized() throws Exception {
        when(authService.refreshToken("invalid-token"))
                .thenThrow(new BadCredentialsException("Refresh token không hợp lệ hoặc đã hết hạn"));

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"invalid-token\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(401));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"refreshToken\":\"\"}", "{\"refreshToken\":\"   \"}"})
    void emptyRefreshTokenReturnsBadRequest(String body) throws Exception {
        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(authService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:3000", "http://localhost:5173"})
    void allowedOriginsCanPreflightProtectedRoutesWithoutAuthentication(String origin) throws Exception {
        for (String path : List.of("/api/seed/products", "/api/categories/category-id/subcategories")) {
            mockMvc.perform(options(path)
                            .header(HttpHeaders.ORIGIN, origin)
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin))
                    .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
        }
        verifyNoInteractions(categoryService, productSeedService);
    }

    @Test
    void profilePutPreflightDoesNotRequireAccessToken() throws Exception {
        mockMvc.perform(options("/api/users/profile")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PUT")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"));
        verifyNoInteractions(userService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://untrusted.example", "http://localhost:3001",
            "http://localhost:3000.evil.example", "https://localhost:3000", "null"})
    void unlistedOriginsCannotPreflight(String origin) throws Exception {
        mockMvc.perform(options("/api/users/profile")
                        .header(HttpHeaders.ORIGIN, origin)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PUT"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        verifyNoInteractions(userService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:3000", "http://localhost:5173"})
    void publicGetHasCorsHeadersForAllowedOrigin(String origin) throws Exception {
        mockMvc.perform(get("/api/categories").header(HttpHeaders.ORIGIN, origin))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin));
        verify(categoryService).getAllCategories();
    }

    @Test
    void unlistedOriginIsRejectedBeforePublicControllerRuns() throws Exception {
        mockMvc.perform(get("/api/categories").header(HttpHeaders.ORIGIN, "http://untrusted.example"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        verifyNoInteractions(categoryService);
    }

    @Test
    void unauthorizedResponseRetainsCorsHeadersForFrontend() throws Exception {
        mockMvc.perform(put("/api/users/password")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(401))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        verifyNoInteractions(userService);
    }

    @Test
    void allowedOriginDoesNotGiveRegularUserAdminPermission() throws Exception {
        mockMvc.perform(post("/api/seed/products")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken(UserEnum.USER)))
                .andExpect(status().isForbidden())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"))
                .andExpect(jsonPath("$.statusCode").value(403));
        verifyNoInteractions(productSeedService);
    }

    @Test
    void disallowedPreflightMethodIsRejected() throws Exception {
        mockMvc.perform(options("/api/categories")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "TRACE"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(categoryService);
    }

    @Test
    void disallowedPreflightHeaderIsRejected() throws Exception {
        mockMvc.perform(options("/api/categories")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "x-not-allowed"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(categoryService);
    }

    @Test
    void invalidTokenDoesNotMakePublicCatalogPrivate() throws Exception {
        mockMvc.perform(get("/api/categories").header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token"))
                .andExpect(status().isOk());
        verify(categoryService).getAllCategories();
    }

    private String accessToken(UserEnum role) {
        return jwtService.generateToken(tokenUser(role));
    }

    private User tokenUser(UserEnum role) {
        return User.builder().id("user-id").email("user@example.com").role(role).build();
    }
}
