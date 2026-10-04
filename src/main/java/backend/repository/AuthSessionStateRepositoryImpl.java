package backend.repository;

import backend.model.AuthSession;
import org.springframework.data.mongodb.core.*;
import org.springframework.data.mongodb.core.query.*;
import java.time.Instant;

public class AuthSessionStateRepositoryImpl implements AuthSessionStateRepository {
    private final MongoTemplate mongoTemplate;

    public AuthSessionStateRepositoryImpl(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public AuthSession rotate(String sessionId, String userId, long version, String oldHash, String newHash, Instant now) {
        Criteria criteria = identity(sessionId, userId, version).and("revoked").is(false)
                .and("refreshIdHash").is(oldHash).and("expiresAt").gt(now);
        return mongoTemplate.findAndModify(Query.query(criteria), new Update().set("refreshIdHash", newHash),
                FindAndModifyOptions.options().returnNew(true), AuthSession.class);
    }

    @Override
    public void revoke(String sessionId, String userId, long version) {
        mongoTemplate.updateFirst(Query.query(identity(sessionId, userId, version)),
                new Update().set("revoked", true), AuthSession.class);
    }

    private Criteria identity(String sessionId, String userId, long version) {
        return Criteria.where("_id").is(sessionId).and("userId").is(userId).and("tokenVersion").is(version);
    }
}
