package backend.model;

import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.MongoId;
import org.springframework.data.mongodb.core.mapping.FieldType;
import java.time.Instant;
import java.util.Map;

/** Append-only through the application. No save/update/delete repository or HTTP endpoint. */
@Document(collection = "admin_audit_events")
public record AdminAuditEvent(@MongoId(FieldType.STRING) String id, int schemaVersion,
                              String actorId, AdminAuditAction action, String resourceId,
                              Map<String, String> before, Map<String, String> after,
                              String reason, Instant occurredAt) {}
