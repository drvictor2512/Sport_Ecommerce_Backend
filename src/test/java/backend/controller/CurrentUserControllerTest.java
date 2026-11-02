package backend.controller;

import backend.configure.JwtAuthenticationFilter;
import backend.configure.SecurityConfig;
import backend.configure.SecurityErrorHandler;
import backend.exception.GlobalExceptionHandler;
import backend.model.OtpPurpose;
import backend.model.User;
import backend.model.UserEnum;
import backend.model.UserStatus;
import backend.repository.UserRepository;
import backend.service.CloudinaryService;
import backend.service.JwtService;
import backend.service.OtpService;
import backend.service.UserService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(properties = {
        "app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256",
        "app.jwt.expiration-ms=60000", "app.jwt.refresh-expiration-ms=3600000",
        "app.cors.allowed-origins=http://localhost:3000",
        "debug=false", "logging.level.root=WARN"
})
@ContextConfiguration(classes = {
        UserController.class, UserService.class, JwtService.class, JwtAuthenticationFilter.class,
        SecurityConfig.class, SecurityErrorHandler.class, GlobalExceptionHandler.class, backend.service.TokenSessionService.class
})
class CurrentUserControllerTest {
    private static final String SECRET = "test-signing-key-with-at-least-32-bytes-for-hs256";
    private static final String INVALID_ACCOUNT = "Vui lòng đăng nhập bằng access token hợp lệ";
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 10, 1, 8, 0, 5);
    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwtService;
    @MockitoBean private UserRepository repository;
    @MockitoBean private OtpService otpService;
    @MockitoBean private backend.service.MediaService cloudinaryService;
    @MockitoBean private backend.repository.AuthSessionRepository authSessionRepository;
    @MockitoBean private PasswordEncoder passwordEncoder;
    private User user;

    @BeforeEach
    void setUp() {
        user = User.builder().id("user-id").email("user@example.com").fullName("Student")
                .phone("0123456789").address("Test address").avatar("https://example.com/avatar.png")
                .role(UserEnum.USER).status(UserStatus.ACTIVE)
                .createdAt(CREATED).updatedAt(CREATED.plusHours(1)).lastLogin(CREATED.plusHours(2))
                .password("private-password-hash").otp("private-otp-hash").otpPurpose(OtpPurpose.RESET_PASSWORD)
                .otpExpiredAt(CREATED.plusMinutes(5)).otpLastSentAt(CREATED).otpSendWindowStartedAt(CREATED)
                .otpSendCount(3).otpVerificationAttempts(2).failedLoginAttempts(2).build();
    }

    @AfterEach
    void readsNeverWriteOrContactExternalServices() {
        verify(repository, never()).save(any());
        verifyNoInteractions(otpService, cloudinaryService, passwordEncoder);
    }

    @ParameterizedTest
    @EnumSource(UserEnum.class)
    void userAndAdminCanReadTheirOwnProfileWithAccessToken(UserEnum role) throws Exception {
        user.setRole(role);
        findUser();

        var result = mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken(role)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.statusCode").value(200))
                .andExpect(jsonPath("$.message").value("Lấy thông tin tài khoản thành công"))
                .andExpect(jsonPath("$.data.length()").value(11))
                .andExpect(jsonPath("$.data.id").value(user.getId()))
                .andExpect(jsonPath("$.data.email").value(user.getEmail()))
                .andExpect(jsonPath("$.data.fullName").value(user.getFullName()))
                .andExpect(jsonPath("$.data.phone").value(user.getPhone()))
                .andExpect(jsonPath("$.data.address").value(user.getAddress()))
                .andExpect(jsonPath("$.data.avatar").value(user.getAvatar()))
                .andExpect(jsonPath("$.data.role").value(role.name()))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.createdAt").value("2026-10-01T08:00:05"))
                .andExpect(jsonPath("$.data.updatedAt").value("2026-10-01T09:00:05"))
                .andExpect(jsonPath("$.data.lastLogin").value("2026-10-01T10:00:05"));

        assertPrivateFieldsAbsent(result);
        verify(repository, times(2)).findById(user.getId());
        verifyNoMoreInteractions(repository);
        assertThat(user.getPassword()).isEqualTo("private-password-hash");
        assertThat(user.getOtp()).isEqualTo("private-otp-hash");
        assertThat(user.getOtpSendCount()).isEqualTo(3);
        assertThat(user.getUpdatedAt()).isEqualTo(CREATED.plusHours(1));
        assertThat(user.getLastLogin()).isEqualTo(CREATED.plusHours(2));
    }

    @ParameterizedTest
    @ValueSource(strings = {"userId", "id", "email"})
    void queryParametersCannotSelectAnotherAccount(String parameter) throws Exception {
        findUser();

        mockMvc.perform(get("/api/users/me").param(parameter, "another-user-id")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken(UserEnum.USER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(user.getId()));

        verify(repository, times(2)).findById(user.getId());
        verifyNoMoreInteractions(repository);
    }

    @Test
    void customIdentityHeaderCannotSelectAnotherAccount() throws Exception {
        findUser();

        mockMvc.perform(get("/api/users/me").header("X-User-Id", "another-user-id")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken(UserEnum.USER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(user.getId()));

        verify(repository, times(2)).findById(user.getId());
        verifyNoMoreInteractions(repository);
    }

    @Test
    void eachReadUsesCurrentDatabaseProfileInsteadOfJwtClaimsOrCachedData() throws Exception {
        String token = accessToken(UserEnum.ADMIN);
        User changed = User.builder().id(user.getId()).email("updated@example.com").fullName("Updated student")
                .avatar("https://example.com/new-avatar.png").role(UserEnum.USER).status(UserStatus.ACTIVE).build();
        when(repository.findById(user.getId())).thenReturn(Optional.of(user), Optional.of(user), Optional.of(changed), Optional.of(changed));

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.fullName").value("Student"))
                .andExpect(jsonPath("$.data.role").value("USER"));
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.email").value("updated@example.com"))
                .andExpect(jsonPath("$.data.fullName").value("Updated student"))
                .andExpect(jsonPath("$.data.avatar").value("https://example.com/new-avatar.png"))
                .andExpect(jsonPath("$.data.role").value("USER"));

        verify(repository, times(4)).findById(user.getId());
        verifyNoMoreInteractions(repository);
    }

    @Test
    void deletedUserWithStillValidAccessTokenReceives401WithoutProfile() throws Exception {
        expectInvalidAccount(accessToken(UserEnum.USER));

        verify(repository).findById(user.getId());
        verifyNoMoreInteractions(repository);
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(value = UserStatus.class, names = {"INACTIVE", "LOCKED", "PENDING_VERIFICATION"})
    void changedAccountStatusRejectsPreviouslyIssuedAccessToken(UserStatus status) throws Exception {
        String token = accessToken(UserEnum.USER);
        user.setStatus(status);
        findUser();

        expectInvalidAccount(token);

        verify(repository).findById(user.getId());
        verifyNoMoreInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"absent", "past", "future"})
    void lockedFlagRejectsAccessWithoutImplicitlyUnlocking(String expiry) throws Exception {
        String token = accessToken(UserEnum.USER);
        user.setLocked(true);
        user.setLockedUntil(switch (expiry) {
            case "past" -> LocalDateTime.now().minusDays(1);
            case "future" -> LocalDateTime.now().plusDays(1);
            default -> null;
        });
        findUser();

        expectInvalidAccount(token);

        assertThat(user.isLocked()).isTrue();
        verify(repository).findById(user.getId());
        verifyNoMoreInteractions(repository);
    }

    @Test
    void missingAccessTokenIsRejectedBeforeDatabaseLookup() throws Exception {
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.ORIGIN, "http://localhost:3000"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.statusCode").value(401))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"));

        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bearer ", "Bearer broken-token", "Basic fake-token"})
    void invalidAuthenticationHeaderIsRejectedBeforeDatabaseLookup(String authorization) throws Exception {
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.statusCode").value(401))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));

        verifyNoInteractions(repository);
    }

    @Test
    void refreshTokenCannotBeUsedAsBearerAccessToken() throws Exception {
        String token = jwtService.generateRefreshToken(tokenIdentity(UserEnum.USER));

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.statusCode").value(401));

        verifyNoInteractions(repository);
    }

    @Test
    void expiredAccessTokenIsRejectedBeforeDatabaseLookup() throws Exception {
        expectTokenRejection(rawAccessToken(SECRET, new Date(System.currentTimeMillis() - 1000)));
    }

    @Test
    void accessTokenSignedWithAnotherSecretIsRejectedBeforeDatabaseLookup() throws Exception {
        expectTokenRejection(rawAccessToken("different-test-secret-with-at-least-32-bytes", new Date(System.currentTimeMillis() + 60000)));
    }

    @ParameterizedTest
    @EnumSource(UserEnum.class)
    void noGetByArbitraryUserIdEndpointIsExposed(UserEnum role) throws Exception {
        findUser();
        mockMvc.perform(get("/api/users/another-user-id")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken(role)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.statusCode").value(404));

        verify(repository).findById(user.getId());
        verifyNoMoreInteractions(repository);
    }

    @Test
    void browserPreflightDoesNotRequireJwtOrFetchProfile() throws Exception {
        mockMvc.perform(options("/api/users/me").header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, "Authorization"));

        verifyNoInteractions(repository);
    }

    private void expectInvalidAccount(String token) throws Exception {
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.statusCode").value(401))
                .andExpect(jsonPath("$.message").value(INVALID_ACCOUNT))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    private void expectTokenRejection(String token) throws Exception {
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.statusCode").value(401))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));

        verifyNoInteractions(repository);
    }

    private void assertPrivateFieldsAbsent(ResultActions result) throws Exception {
        for (String field : new String[]{"password", "otp", "otpExpiredAt", "otpPurpose", "otpLastSentAt",
                "otpSendWindowStartedAt", "otpSendCount", "otpVerificationAttempts", "failedLoginAttempts", "locked", "lockedUntil"}) {
            result.andExpect(jsonPath("$.data." + field).doesNotExist());
        }
        result.andExpect(response -> assertThat(response.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("private-password-hash", "private-otp-hash"));
    }

    private void findUser() {
        when(repository.findById(user.getId())).thenReturn(Optional.of(user));
    }

    private String accessToken(UserEnum role) {
        return jwtService.generateToken(tokenIdentity(role));
    }

    private User tokenIdentity(UserEnum role) {
        return User.builder().id(user.getId()).email(user.getEmail()).role(role).build();
    }

    private String rawAccessToken(String signingSecret, Date expiration) {
        return Jwts.builder().setSubject(user.getId()).claim("type", "access").claim("role", "USER")
                .setIssuedAt(new Date(System.currentTimeMillis() - 60000)).setExpiration(expiration)
                .signWith(Keys.hmacShaKeyFor(signingSecret.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256).compact();
    }
}
