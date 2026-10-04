package backend.configure;

import org.springframework.context.annotation.*;
import org.springframework.data.mongodb.config.EnableMongoAuditing;
import org.springframework.data.auditing.DateTimeProvider;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

@Configuration
@Profile("!test")
@EnableMongoAuditing(dateTimeProviderRef = "utcDateTimeProvider")
public class MongoAuditingConfig {
    @Bean
    public org.springframework.data.mongodb.core.convert.MongoCustomConversions utcMongoConversions() {
        return org.springframework.data.mongodb.core.convert.MongoCustomConversions.create(adapter -> adapter.useNativeDriverJavaTimeCodecs());
    }
    @Bean
    public DateTimeProvider utcDateTimeProvider() {
        return () -> Optional.of(LocalDateTime.now(ZoneOffset.UTC));
    }
}
