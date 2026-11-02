package backend.service;

import backend.model.*;
import backend.repository.*;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TokenSessionServiceTest {
    private UserRepository users;
    private AuthSessionRepository sessions;
    private JwtService jwt;
    private TokenSessionService service;
    private User user;
    private static final String SECRET = "test-signing-key-with-at-least-32-bytes-for-hs256";

    @BeforeEach
    void setup() {
        users = mock(UserRepository.class); sessions = mock(AuthSessionRepository.class); jwt = new JwtService();
        ReflectionTestUtils.setField(jwt, "secret", SECRET);
        ReflectionTestUtils.setField(jwt, "expirationMs", 60_000L);
        ReflectionTestUtils.setField(jwt, "refreshExpirationMs", 3_600_000L);
        user = User.builder().id("user-id").email("user@example.com").status(UserStatus.ACTIVE).role(UserEnum.USER).build();
        service = new TokenSessionService(users, sessions, jwt);
    }

    @Test void loginCreatesRandomSessionAndStoresOnlyARefreshDigest() {
        var tokens = service.start(user);
        Claims refresh = jwt.parseRefreshToken(tokens.getRefreshToken());
        var captor = org.mockito.ArgumentCaptor.forClass(AuthSession.class);
        verify(sessions).insert(captor.capture());
        AuthSession stored = captor.getValue();
        assertThat(stored.getId()).isEqualTo(refresh.get("sid"));
        assertThat(stored.getRefreshIdHash()).hasSize(64).isEqualTo(TokenSessionService.digest(refresh.getId()))
                .isNotEqualTo(tokens.getRefreshToken());
        assertThat(stored.getTokenVersion()).isZero();
        assertThat(stored.isRevoked()).isFalse();
        assertThat(jwt.parseAccessToken(tokens.getToken()).get("ver", Integer.class)).isZero();
    }

    @Test void refreshUsesAtomicRotationAndDoesNotExtendTheSession() {
        var original = service.start(user);
        var claims = jwt.parseRefreshToken(original.getRefreshToken());
        when(users.findById(user.getId())).thenReturn(Optional.of(user));
        when(sessions.rotate(eq(claims.get("sid", String.class)), eq(user.getId()), eq(0L), eq(TokenSessionService.digest(claims.getId())), anyString(), any()))
                .thenReturn(AuthSession.builder().expiresAt(claims.getExpiration().toInstant()).build());
        var result = service.refresh(original.getRefreshToken());
        var rotated = jwt.parseRefreshToken(result.getRefreshToken());
        assertThat(rotated.getId()).isNotEqualTo(claims.getId());
        assertThat(rotated.get("sid")).isEqualTo(claims.get("sid"));
        assertThat(rotated.getExpiration()).isEqualTo(claims.getExpiration());
        assertThat(result.getToken()).isNotEqualTo(original.getToken());
    }

    @Test void replayRevokesTheRefreshFamily() {
        var token = jwt.generateRefreshToken(user);
        var claims = jwt.parseRefreshToken(token);
        when(users.findById(user.getId())).thenReturn(Optional.of(user));
        assertThatThrownBy(() -> service.refresh(token)).isInstanceOf(BadCredentialsException.class);
        verify(sessions).revoke(claims.get("sid", String.class), user.getId(), 0L);
    }

    @Test void changedVersionRejectsOldAccessAndRefreshBeforeSessionMutation() {
        String access = jwt.generateToken(user), refresh = jwt.generateRefreshToken(user);
        user.setTokenVersion(1);
        when(users.findById(user.getId())).thenReturn(Optional.of(user));
        assertThatThrownBy(() -> service.currentAccount(jwt.parseAccessToken(access))).isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> service.refresh(refresh)).isInstanceOf(BadCredentialsException.class);
        verifyNoInteractions(sessions);
    }

    @ParameterizedTest @EnumSource(value = UserStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    void nonActiveAccountsCannotUseOldTokens(UserStatus status) {
        String token = jwt.generateToken(user);
        user.setStatus(status);
        when(users.findById(user.getId())).thenReturn(Optional.of(user));
        assertThatThrownBy(() -> service.currentAccount(jwt.parseAccessToken(token))).isInstanceOf(BadCredentialsException.class);
    }

    @Test void lockedAccountCannotUseOldAccessToken() {
        String token = jwt.generateToken(user); user.setLocked(true);
        when(users.findById(user.getId())).thenReturn(Optional.of(user));
        assertThatThrownBy(() -> service.currentAccount(jwt.parseAccessToken(token))).isInstanceOf(BadCredentialsException.class);
    }

    @Test void currentRoleComesFromDatabaseNotFromAnOldAdminClaim() {
        user.setRole(UserEnum.ADMIN); String token = jwt.generateToken(user); user.setRole(UserEnum.USER);
        when(users.findById(user.getId())).thenReturn(Optional.of(user));
        assertThat(service.currentAccount(jwt.parseAccessToken(token)).getRole()).isEqualTo(UserEnum.USER);
    }

    @Test void deletedAccountCannotUseTokens() {
        assertThatThrownBy(() -> service.currentAccount(jwt.parseAccessToken(jwt.generateToken(user))))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test void logoutIncrementsAccountVersionWithoutSavingASnapshot() {
        when(users.revokeTokens(eq(user.getId()), any())).thenReturn(true);
        service.logoutAll(user.getId());
        verify(users).revokeTokens(eq(user.getId()), any());
        verify(users, never()).save(any(User.class));
        verifyNoInteractions(sessions);
    }

    @ParameterizedTest @MethodSource("badVersions")
    void missingOrMalformedVersionIsRejected(Object version) {
        String token = Jwts.builder().setSubject(user.getId()).claim("type", "access").claim("role", "USER")
                .claim("ver", version).setExpiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(java.nio.charset.StandardCharsets.UTF_8)), SignatureAlgorithm.HS256).compact();
        assertThatThrownBy(() -> jwt.parseAccessToken(token)).isInstanceOf(JwtException.class);
    }
    static Object[] badVersions() { return new Object[]{null, "0", -1, 0.5, true}; }
}
