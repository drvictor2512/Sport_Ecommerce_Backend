package backend.repository;

import backend.model.AuthSession;
import java.time.Instant;

public interface AuthSessionStateRepository {
    AuthSession rotate(String sessionId, String userId, long version, String oldHash, String newHash, Instant now);
    void revoke(String sessionId, String userId, long version);
}
