package backend.service;

import backend.model.User;
import backend.model.UserEnum;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;
import java.time.Instant;

@Service
public class JwtService {

    @Value("${app.jwt.secret}")
    private String secret;

    @Value("${app.jwt.expiration-ms}")
    private long expirationMs;

    @Value("${app.jwt.refresh-expiration-ms}")
    private long refreshExpirationMs;

    private SecretKey getKey() {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String generateToken(User user) {
        Date now = new Date();
        Date expiration = new Date(now.getTime() + expirationMs);
        return Jwts.builder()
                .setSubject(user.getId())
                .claim("type", "access")
                .claim("ver", user.getTokenVersion())
                .setId(UUID.randomUUID().toString())
                .claim("email", user.getEmail())
                .claim("role", user.getRole().name())
                .setIssuedAt(now)
                .setExpiration(expiration)
                .signWith(getKey(), SignatureAlgorithm.HS256)
                .compact();
    }

    public String generateRefreshToken(User user) {
        return generateRefreshToken(user, UUID.randomUUID().toString(), UUID.randomUUID().toString(), refreshExpiresAt());
    }

    public Instant refreshExpiresAt() {
        return Instant.now().plusMillis(refreshExpirationMs);
    }

    public String generateRefreshToken(User user, String sessionId, String refreshId, Instant expiresAt) {
        Date now = new Date();
        Date expiration = Date.from(expiresAt);
        return Jwts.builder()
                .setSubject(user.getId())
                .claim("type", "refresh")
                .claim("ver", user.getTokenVersion())
                .claim("sid", sessionId)
                .setId(refreshId)
                .setIssuedAt(now)
                .setExpiration(expiration)
                .signWith(getKey(), SignatureAlgorithm.HS256)
                .compact();
    }
    public Claims parseAccessToken(String token) {
        Claims claims = parseToken(token, "access");
        String role = claims.get("role", String.class);
        if (role == null) {
            throw new MalformedJwtException("Access token must contain a role");
        }
        UserEnum.valueOf(role);
        return claims;
    }

    public Claims parseRefreshToken(String token) {
        Claims claims = parseToken(token, "refresh");
        if (!(claims.get("sid") instanceof String sid) || sid.isBlank()
                || !(claims.get("jti") instanceof String id) || id.isBlank()) {
            throw new MalformedJwtException("Refresh token must contain session and refresh identifiers");
        }
        return claims;
    }

    @jakarta.annotation.PostConstruct
    public void validateConfiguration() {
        getKey();
        if (secret.startsWith("CHANGE_ME")) throw new IllegalArgumentException("Replace the example JWT secret with a random private secret");
        if (expirationMs <= 0 || refreshExpirationMs <= expirationMs) {
            throw new IllegalArgumentException("JWT lifetimes must be positive; refresh lifetime must exceed access lifetime");
        }
    }

    private Claims parseToken(String token, String type) {
        Claims claims = Jwts.parserBuilder()
                .setSigningKey(getKey())
                .require("type", type)
                .build()
                .parseClaimsJws(token)
                .getBody();
        if (claims.getSubject() == null || claims.getSubject().isBlank()) {
            throw new MalformedJwtException("Token must contain a subject");
        }
        if (claims.getExpiration() == null) {
            throw new MalformedJwtException("Token must contain an expiration");
        }
        tokenVersion(claims);
        return claims;
    }

    public long tokenVersion(Claims claims) {
        Object version = claims.get("ver");
        if (!(version instanceof Integer || version instanceof Long) || ((Number) version).longValue() < 0) {
            throw new MalformedJwtException("Token must contain a valid version");
        }
        return ((Number) version).longValue();
    }
}
