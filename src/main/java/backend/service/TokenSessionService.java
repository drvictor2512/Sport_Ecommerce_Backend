package backend.service;

import backend.dto.user.TokenResponse;
import backend.model.*;
import backend.repository.*;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class TokenSessionService {
    private final UserRepository users;
    private final AuthSessionRepository sessions;
    private final JwtService jwt;

    public TokenSessionService(UserRepository users, AuthSessionRepository sessions, JwtService jwt) {
        this.users = users;
        this.sessions = sessions;
        this.jwt = jwt;
    }

    public TokenResponse start(User user) {
        String sessionId = UUID.randomUUID().toString();
        String refreshId = UUID.randomUUID().toString();
        Instant expiresAt = jwt.refreshExpiresAt();
        sessions.insert(AuthSession.builder().id(sessionId).userId(user.getId()).tokenVersion(user.getTokenVersion())
                .refreshIdHash(digest(refreshId)).expiresAt(expiresAt).build());
        return new TokenResponse(jwt.generateToken(user), jwt.generateRefreshToken(user, sessionId, refreshId, expiresAt));
    }

    public User currentAccount(Claims claims) {
        User user = users.findById(claims.getSubject()).orElseThrow(this::invalid);
        if (user.isLocked() || user.getStatus() != UserStatus.ACTIVE || user.getRole() == null
                || user.getTokenVersion() != jwt.tokenVersion(claims)) {
            throw invalid();
        }
        return user;
    }

    public TokenResponse refresh(String token) {
        Claims claims;
        try {
            claims = jwt.parseRefreshToken(token);
        } catch (JwtException | IllegalArgumentException e) {
            throw invalid();
        }
        User user = currentAccount(claims);
        String sessionId = claims.get("sid", String.class);
        String oldId = claims.getId();
        if (sessionId == null || sessionId.isBlank() || oldId == null || oldId.isBlank()) throw invalid();
        String newId = UUID.randomUUID().toString();
        AuthSession rotated = sessions.rotate(sessionId, user.getId(), user.getTokenVersion(), digest(oldId), digest(newId), Instant.now());
        if (rotated == null) {
            // A replay revokes the refresh family. Access JWTs still expire or are revoked by account version.
            sessions.revoke(sessionId, user.getId(), user.getTokenVersion());
            throw invalid();
        }
        return new TokenResponse(jwt.generateToken(user), jwt.generateRefreshToken(user, sessionId, newId, rotated.getExpiresAt()));
    }

    public void logoutAll(String userId) {
        if (!users.revokeTokens(userId, LocalDateTime.now(java.time.ZoneOffset.UTC))) throw invalid();
    }

    static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JVM", e);
        }
    }

    private BadCredentialsException invalid() {
        return new BadCredentialsException("Token hoặc tài khoản không còn hợp lệ. Vui lòng đăng nhập lại");
    }
}
