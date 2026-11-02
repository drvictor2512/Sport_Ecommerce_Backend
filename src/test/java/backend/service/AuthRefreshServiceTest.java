package backend.service;

import backend.dto.user.TokenResponse;
import backend.model.User;
import backend.model.UserEnum;
import backend.model.UserStatus;
import backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthRefreshServiceTest {
    @Mock
    private UserRepository userRepository;
    @Mock private backend.repository.AuthSessionRepository sessions;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Spy
    private JwtService jwtService = new JwtService();
    @InjectMocks
    private AuthService authService;

    private User user;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(authService, "tokenSessionService", new TokenSessionService(userRepository, sessions, jwtService));
        ReflectionTestUtils.setField(jwtService, "secret", "test-signing-key-with-at-least-32-bytes-for-hs256");
        ReflectionTestUtils.setField(jwtService, "expirationMs", 60000L);
        ReflectionTestUtils.setField(jwtService, "refreshExpirationMs", 3600000L);
        user = User.builder().id("user-id").email("user@example.com")
                .role(UserEnum.USER).status(UserStatus.ACTIVE).build();
    }

    @Test
    void validRefreshTokenIssuesAccessTokenUsingCurrentRoleWithoutExtendingSession() {
        String refreshToken = jwtService.generateRefreshToken(user);
        long originalExpiration = jwtService.parseRefreshToken(refreshToken).getExpiration().getTime();
        clearInvocations(jwtService);
        user.setRole(UserEnum.ADMIN);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(sessions.rotate(anyString(), eq(user.getId()), eq(0L), anyString(), anyString(), any()))
                .thenReturn(backend.model.AuthSession.builder().expiresAt(java.time.Instant.ofEpochMilli(originalExpiration)).build());

        TokenResponse response = authService.refreshToken(refreshToken);

        assertEquals("ADMIN", jwtService.parseAccessToken(response.getToken()).get("role", String.class));
        assertNotEquals(refreshToken, response.getRefreshToken());
        assertEquals(originalExpiration, jwtService.parseRefreshToken(response.getRefreshToken()).getExpiration().getTime());
        verify(jwtService, never()).generateRefreshToken(any(User.class));
        verify(userRepository, never()).save(any(User.class));
        verifyNoInteractions(passwordEncoder);
        assertNull(user.getLastLogin());
    }

    @Test
    void accessTokenCannotBeUsedToRefresh() {
        String accessToken = jwtService.generateToken(user);
        clearInvocations(jwtService);

        assertThrows(BadCredentialsException.class, () -> authService.refreshToken(accessToken));

        verifyNoInteractions(userRepository);
        verify(jwtService, never()).generateToken(any(User.class));
    }

    @Test
    void malformedRefreshTokenIsRejected() {
        assertThrows(BadCredentialsException.class, () -> authService.refreshToken("invalid-token"));

        verifyNoInteractions(userRepository);
        verify(jwtService, never()).generateToken(any(User.class));
    }

    @Test
    void expiredRefreshTokenIsRejected() {
        ReflectionTestUtils.setField(jwtService, "refreshExpirationMs", -1000L);
        String refreshToken = jwtService.generateRefreshToken(user);

        assertThrows(BadCredentialsException.class, () -> authService.refreshToken(refreshToken));

        verifyNoInteractions(userRepository);
        verify(jwtService, never()).generateToken(any(User.class));
    }

    @Test
    void deletedUserCannotRefresh() {
        String refreshToken = jwtService.generateRefreshToken(user);
        when(userRepository.findById(user.getId())).thenReturn(Optional.empty());

        assertThrows(BadCredentialsException.class, () -> authService.refreshToken(refreshToken));

        verify(jwtService, never()).generateToken(any(User.class));
    }

    @ParameterizedTest
    @EnumSource(value = UserStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    void nonActiveUserCannotRefresh(UserStatus status) {
        user.setStatus(status);
        assertUserCannotRefresh();
    }

    @Test
    void userWithMissingStatusCannotRefresh() {
        user.setStatus(null);
        assertUserCannotRefresh();
    }

    @Test
    void lockedActiveUserCannotRefresh() {
        user.setLocked(true);
        assertUserCannotRefresh();
    }

    private void assertUserCannotRefresh() {
        String refreshToken = jwtService.generateRefreshToken(user);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        assertThrows(BadCredentialsException.class, () -> authService.refreshToken(refreshToken));

        verify(jwtService, never()).generateToken(any(User.class));
        verify(userRepository, never()).save(any(User.class));
    }
}
