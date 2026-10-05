package backend.service;

import com.mongodb.*;
import com.mongodb.client.ClientSession;
import org.springframework.dao.DataAccessException;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/** Session-bound Spring operations; driver handles transient retry and unknown-commit retry separately. */
@Component
public class OrderTransactions {
    private final MongoTemplate template;
    private final TransactionOptions options = TransactionOptions.builder().readConcern(ReadConcern.SNAPSHOT)
            .writeConcern(WriteConcern.MAJORITY).readPreference(ReadPreference.primary()).timeout(15L, TimeUnit.SECONDS).build();

    public OrderTransactions(MongoTemplate template) { this.template = template; }

    public <T> T execute(Function<MongoOperations, T> work) {
        try (ClientSession session = template.getMongoDatabaseFactory().getSession(ClientSessionOptions.builder().build())) {
            return session.withTransaction(() -> {
                try { return work.apply(template.withSession(session)); }
                catch (DataAccessException e) {
                    // Spring translates Mongo exceptions. Restore error labels for the driver's retry rules.
                    for (Throwable cause = e; cause != null; cause = cause.getCause())
                        if (cause instanceof MongoException mongo) throw mongo;
                    throw e;
                }
            }, options);
        } catch (MongoException e) {
            DataAccessException translated = template.getExceptionTranslator().translateExceptionIfPossible(e);
            if (translated != null) throw translated;
            throw new org.springframework.dao.DataAccessResourceFailureException("Checkout transaction unavailable", e);
        }
    }
}
