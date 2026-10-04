package backend.model;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import java.time.Instant;

@Data
@NoArgsConstructor
@Document("auth_rate_limits")
public class AuthRateLimit {
    @Id private String id;
    private long count;
    private Instant expiresAt;
}
