package backend.dto.audit;

import backend.model.AdminAuditAction;
import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

@Data
public class AdminAuditSearchRequest {
    @Min(0) @Max(10000) private int page = 0;
    @Min(1) @Max(100) private int size = 20;
    private AdminAuditAction action;
    @Size(max = 100) @Pattern(regexp = "\\S{1,100}") private String actorId;
    @Size(max = 100) @Pattern(regexp = "\\S{1,100}") private String resourceId;
    public PageRequest pageable() {
        return PageRequest.of(page, size, Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.asc("id")));
    }
}
