package backend.dto.product;

import java.time.LocalDateTime;

/** Latest delete/restore metadata, returned only by management reads and restore. */
public record ProductLifecycleAuditDTO(LocalDateTime lastDeletedAt, String lastDeletedBy,
                                       LocalDateTime lastRestoredAt, String lastRestoredBy) {
}
