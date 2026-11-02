package backend.service;

import backend.exception.OtpRateLimitException;
import backend.model.AuthRateLimit;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.*;
import org.springframework.data.mongodb.core.query.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthRateLimitServiceTest {
    @Test void exhaustedIpDoesNotConsumeTheGlobalBudget() {
        var mongo = mock(MongoTemplate.class);
        // A conditional update returns null when the existing bucket has no remaining capacity.
        assertThatThrownBy(() -> new AuthRateLimitService(mongo, 30, 300).check("127.0.0.1"))
                .isInstanceOf(OtpRateLimitException.class);
        var query = org.mockito.ArgumentCaptor.forClass(Query.class);
        verify(mongo).findAndModify(query.capture(), any(Update.class), any(FindAndModifyOptions.class), eq(AuthRateLimit.class));
        assertThat(query.getValue().getQueryObject().getString("_id")).startsWith("ip:");
        verify(mongo).upsert(any(Query.class), any(Update.class), eq(AuthRateLimit.class));
        verifyNoMoreInteractions(mongo);
    }

    @Test void concurrentBucketCreationDoesNotRejectARequestWithAvailableQuota() {
        var mongo = mock(MongoTemplate.class);
        when(mongo.upsert(any(Query.class), any(Update.class), eq(AuthRateLimit.class)))
                .thenThrow(new DuplicateKeyException("another request created the bucket"));
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(AuthRateLimit.class)))
                .thenReturn(new AuthRateLimit());

        assertThatCode(() -> new AuthRateLimitService(mongo, 5, 100).check("127.0.0.1")).doesNotThrowAnyException();
        var options = org.mockito.ArgumentCaptor.forClass(FindAndModifyOptions.class);
        verify(mongo, times(2)).findAndModify(any(Query.class), any(Update.class), options.capture(), eq(AuthRateLimit.class));
        assertThat(options.getAllValues()).allMatch(option -> !option.isUpsert());
    }
}
