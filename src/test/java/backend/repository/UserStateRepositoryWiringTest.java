package backend.repository;

import backend.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserStateRepositoryWiringTest {
    @Test
    void springDiscoversCustomFragmentAndRoutesMethodWithoutAnyMongoClient() {
        try (var context = new AnnotationConfigApplicationContext(RepositoryTestConfiguration.class)) {
            UserRepository repository = context.getBean(UserRepository.class);
            MongoTemplate template = context.getBean(MongoTemplate.class);
            User user = User.builder().id("user-id").password("hash").build();
            assertThat(repository.updateLoginMetadata(user, LocalDateTime.of(2026, 10, 2, 13, 0))).isNull();
            verify(template).findAndModify(any(Query.class), any(Update.class),
                    any(FindAndModifyOptions.class), eq(User.class));
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableMongoRepositories(basePackageClasses = UserRepository.class)
    static class RepositoryTestConfiguration {
        @Bean
        MongoTemplate mongoTemplate() {
            MongoCustomConversions conversions = new MongoCustomConversions(List.of());
            MongoMappingContext mappingContext = new MongoMappingContext();
            mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
            mappingContext.afterPropertiesSet();
            MappingMongoConverter converter = new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, mappingContext);
            converter.setCustomConversions(conversions);
            converter.afterPropertiesSet();
            MongoTemplate template = mock(MongoTemplate.class);
            when(template.getConverter()).thenReturn(converter);
            return template;
        }
    }
}
