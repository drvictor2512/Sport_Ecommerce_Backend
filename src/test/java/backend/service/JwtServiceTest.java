package backend.service;

import backend.model.User;
import backend.model.UserEnum;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {
    private static final String SECRET = "test-signing-key-with-at-least-32-bytes-for-hs256";
    private final JwtService jwtService = new JwtService();
    private final User user = User.builder()
            .id("user-id").email("user@example.com").role(UserEnum.ADMIN).build();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(jwtService, "secret", SECRET);
        ReflectionTestUtils.setField(jwtService, "expirationMs", 60000L);
        ReflectionTestUtils.setField(jwtService, "refreshExpirationMs", 3600000L);
    }

    @Test
    void accessTokenHasIdentityRoleTypeAndAccessLifetime() {
        Claims claims = jwtService.parseAccessToken(jwtService.generateToken(user));

        assertEquals(user.getId(), claims.getSubject());
        assertEquals(user.getEmail(), claims.get("email", String.class));
        assertEquals("ADMIN", claims.get("role", String.class));
        assertEquals("access", claims.get("type", String.class));
        assertEquals(60000L, claims.getExpiration().getTime() - claims.getIssuedAt().getTime());
    }

    @Test
    void refreshTokenHasRefreshTypeAndLifetimeWithoutRole() {
        Claims claims = jwtService.parseRefreshToken(jwtService.generateRefreshToken(user));

        assertEquals(user.getId(), claims.getSubject());
        assertEquals("refresh", claims.get("type", String.class));
        assertNull(claims.get("role"));
        assertEquals(3600000L, claims.getExpiration().getTime() - claims.getIssuedAt().getTime());
    }

    @Test
    void refreshTokenCannotBeParsedAsAccessToken() {
        String token = jwtService.generateRefreshToken(user);
        assertThrows(JwtException.class, () -> jwtService.parseAccessToken(token));
    }

    @Test
    void accessTokenCannotBeParsedAsRefreshToken() {
        String token = jwtService.generateToken(user);
        assertThrows(JwtException.class, () -> jwtService.parseRefreshToken(token));
    }

    @Test
    void legacyTokenWithoutTypeIsRejected() {
        String token = signedToken(user.getId(), null, "ADMIN", new Date(System.currentTimeMillis() + 60000));

        assertThrows(JwtException.class, () -> jwtService.parseAccessToken(token));
        assertThrows(JwtException.class, () -> jwtService.parseRefreshToken(token));
    }

    @Test
    void tokenWithInvalidSignatureIsRejected() {
        String token = jwtService.generateToken(user);
        ReflectionTestUtils.setField(jwtService, "secret", "other-signing-key-with-at-least-32-bytes-for-hs256");

        assertThrows(JwtException.class, () -> jwtService.parseAccessToken(token));
    }

    @Test
    void expiredAccessTokenIsRejected() {
        ReflectionTestUtils.setField(jwtService, "expirationMs", -1000L);
        String token = jwtService.generateToken(user);

        assertThrows(ExpiredJwtException.class, () -> jwtService.parseAccessToken(token));
    }

    @Test
    void expiredRefreshTokenIsRejected() {
        ReflectionTestUtils.setField(jwtService, "refreshExpirationMs", -1000L);
        String token = jwtService.generateRefreshToken(user);

        assertThrows(ExpiredJwtException.class, () -> jwtService.parseRefreshToken(token));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " "})
    void tokenWithBlankSubjectIsRejected(String subject) {
        String token = signedToken(subject, "access", "ADMIN", new Date(System.currentTimeMillis() + 60000));

        assertThrows(JwtException.class, () -> jwtService.parseAccessToken(token));
    }

    @Test
    void accessTokenWithoutRoleIsRejected() {
        String token = signedToken(user.getId(), "access", null, new Date(System.currentTimeMillis() + 60000));

        assertThrows(JwtException.class, () -> jwtService.parseAccessToken(token));
    }

    @Test
    void accessTokenWithUnknownRoleIsRejected() {
        String token = signedToken(user.getId(), "access", "SUPER_ADMIN", new Date(System.currentTimeMillis() + 60000));

        assertThrows(IllegalArgumentException.class, () -> jwtService.parseAccessToken(token));
    }

    @Test
    void tokenWithoutExpirationIsRejected() {
        String accessToken = signedToken(user.getId(), "access", "ADMIN", null);
        String refreshToken = signedToken(user.getId(), "refresh", null, null);

        assertThrows(JwtException.class, () -> jwtService.parseAccessToken(accessToken));
        assertThrows(JwtException.class, () -> jwtService.parseRefreshToken(refreshToken));
    }

    private String signedToken(String subject, String type, String role, Date expiration) {
        return Jwts.builder()
                .setSubject(subject)
                .claim("type", type)
                .claim("ver", 0L)
                .claim("role", role)
                .setExpiration(expiration)
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256)
                .compact();
    }
}
