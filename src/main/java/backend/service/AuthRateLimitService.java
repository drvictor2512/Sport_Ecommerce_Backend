package backend.service;

import backend.model.AuthRateLimit;
import backend.exception.OtpRateLimitException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.*;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.stereotype.Service;
import java.time.Instant;

@Service
public class AuthRateLimitService {
    private final MongoTemplate mongo;
    private final int perIp;
    private final int global;

    public AuthRateLimitService(MongoTemplate mongo, @Value("${app.auth.rate-limit.per-ip-per-minute:30}") int perIp,
                               @Value("${app.auth.rate-limit.global-per-minute:300}") int global) {
        if (perIp <= 0 || global <= 0) throw new IllegalArgumentException("Rate limits must be positive");
        this.mongo = mongo;
        this.perIp = perIp;
        this.global = global;
    }

    public void check(String remoteAddress) {
        long now = Instant.now().getEpochSecond();
        long window = now / 60;
        long endsAt = (window + 1) * 60;
        reserve("ip:" + TokenSessionService.digest(remoteAddress) + ":" + window, perIp, endsAt, now);
        reserve("global:" + window, global, endsAt, now);
    }

    private void reserve(String id, int limit, long endsAt, long now) {
        // Create the bucket independently of quota reservation. Concurrent first upserts may
        // hit the unique _id constraint even though the bucket still has free capacity.
        try {
            mongo.upsert(Query.query(Criteria.where("_id").is(id)),
                    new Update().setOnInsert("count", 0L).setOnInsert("expiresAt", Instant.ofEpochSecond(endsAt)),
                    AuthRateLimit.class);
        } catch (DuplicateKeyException e) {
            // Another request initialized this bucket. Reserve against that existing counter.
        }
        AuthRateLimit result = mongo.findAndModify(Query.query(Criteria.where("_id").is(id).and("count").lt(limit)),
                new Update().inc("count", 1), FindAndModifyOptions.options().returnNew(true), AuthRateLimit.class);
        if (result == null) {
            throw new OtpRateLimitException("Quá nhiều yêu cầu xác thực. Vui lòng chờ rồi thử lại", Math.max(1, endsAt - now));
        }
    }
}
