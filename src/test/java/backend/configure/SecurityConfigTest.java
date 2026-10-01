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
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(properties = {
        "app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256",
        "app.jwt.expiration-ms=60000",
        "app.jwt.refresh-expiration-ms=3600000",
        "debug=false",
        "logging.level.root=WARN"
})
@ContextConfiguration(classes = {
        SecurityConfig.class, JwtAuthenticationFilter.class, JwtService.class, GlobalExceptionHandler.class,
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
                .andExpect(status().isForbidden());

        verifyNoInteractions(categoryService, productSeedService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/categories/category-id/subcategories", "/api/seed/products"})
    void regularUserCannotWriteAdminData(String path) throws Exception {
        mockMvc.perform(post(path)
                        .header("Authorization", "Bearer " + accessToken(UserEnum.USER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Tennis\"}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(categoryService, productSeedService);
    }

    @Test
    void adminCanCreateSubcategory() throws Exception {
        mockMvc.perform(post("/api/categories/category-id/subcategories")
                        .header("Authorization", "Bearer " + accessToken(UserEnum.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Tennis\"}"))
                .andExpect(status().isOk());

        verify(categoryService).createSubCategory(eq("category-id"), any(SubCategoryRequest.class));
    }

    @Test
    void adminCanSeedProducts() throws Exception {
        mockMvc.perform(post("/api/seed/products")
                        .header("Authorization", "Bearer " + accessToken(UserEnum.ADMIN)))
                .andExpect(status().isOk());

        verify(productSeedService).seedProducts();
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
                .andExpect(status().isForbidden());

        verifyNoInteractions(userService);
    }

    @Test
    void refreshTokenCannotSeedProducts() throws Exception {
        String refreshToken = jwtService.generateRefreshToken(tokenUser(UserEnum.ADMIN));

        mockMvc.perform(post("/api/seed/products")
                        .header("Authorization", "Bearer " + refreshToken))
                .andExpect(status().isForbidden());

        verifyNoInteractions(productSeedService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"invalid-token", ""})
    void malformedBearerTokenDoesNotCauseServerError(String token) throws Exception {
        mockMvc.perform(put("/api/users/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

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

    private String accessToken(UserEnum role) {
        return jwtService.generateToken(tokenUser(role));
    }

    private User tokenUser(UserEnum role) {
        return User.builder().id("user-id").email("user@example.com").role(role).build();
    }
}
