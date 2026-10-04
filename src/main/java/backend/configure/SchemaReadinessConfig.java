package backend.configure;

import backend.tools.DataSchema;
import org.springframework.context.annotation.*;
import org.springframework.data.mongodb.core.MongoTemplate;

@Configuration
@Profile("!test")
public class SchemaReadinessConfig {
    @Bean
    public DataSchema requiredDataSchema(MongoTemplate mongoTemplate) {
        DataSchema schema = new DataSchema(mongoTemplate.getDb());
        schema.requireReady();
        return schema;
    }
}
