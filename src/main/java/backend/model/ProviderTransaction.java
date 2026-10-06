package backend.model;

import org.springframework.data.mongodb.core.mapping.*;
import java.time.Instant;

/** Built-in unique _id binds a successful provider transaction to exactly one payment. No TTL. */
@Document("payment_provider_transactions")
public record ProviderTransaction(@MongoId(FieldType.STRING) String id, String paymentId, Instant recordedAt) {}
