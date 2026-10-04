package backend.model;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("auth_sessions")
public class AuthSession {
    @Id private String id;
    private String userId;
    private long tokenVersion;
    // Only a SHA-256 digest of the random refresh identifier is stored, never a JWT.
    private String refreshIdHash;
    private Instant expiresAt;
    private boolean revoked;
}
