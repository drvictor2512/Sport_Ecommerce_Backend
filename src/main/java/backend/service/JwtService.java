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
                .claim("email", user.getEmail())
                .claim("role", user.getRole().name())
                .setIssuedAt(now)
                .setExpiration(expiration)
                .signWith(getKey(), SignatureAlgorithm.HS256)
                .compact();
    }

    public String generateRefreshToken(User user) {
        Date now = new Date();
        Date expiration = new Date(now.getTime() + refreshExpirationMs);
        return Jwts.builder()
                .setSubject(user.getId())
                .claim("type", "refresh")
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
        return parseToken(token, "refresh");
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
        return claims;
    }
}
