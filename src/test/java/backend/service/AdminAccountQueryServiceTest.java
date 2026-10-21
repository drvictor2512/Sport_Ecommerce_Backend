package backend.service;

import backend.dto.user.AdminAccountSearchRequest;
import backend.model.*;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminAccountQueryServiceTest {
    private static ValidatorFactory validation;
    private MongoTemplate mongo;
    private AdminAccountQueryService service;

    @BeforeAll
    static void initValidation() { validation = Validation.buildDefaultValidatorFactory(); }

    @AfterAll
    static void closeValidation() { validation.close(); }

    @BeforeEach
    void setUp() {
        mongo = mock(MongoTemplate.class);
        service = new AdminAccountQueryService(mongo, validation.getValidator());
    }

    @Test
    void combinesLiteralSearchWithFiltersAndPaginatesWithoutCountingOnlyOnePage() {
        var request = new AdminAccountSearchRequest();
        request.setKeyword("  a.*  ");
        request.setRole(UserEnum.USER);
        request.setStatus(UserStatus.ACTIVE);
        request.setLocked(false);
        request.setPage(1);
        request.setSize(2);
        User account = User.builder().id("u1").fullName("A").email("a@example.com").role(UserEnum.USER)
                .status(UserStatus.ACTIVE).password("password-secret").otp("otp-secret").build();
        when(mongo.count(any(Query.class), eq(User.class))).thenReturn(5L);
        when(mongo.find(any(Query.class), eq(User.class))).thenReturn(List.of(account));

        var result = service.list(request);
        assertEquals("u1", result.content().getFirst().id());
        assertEquals(5L, result.totalElements());
        assertEquals(3, result.totalPages());
        ArgumentCaptor<Query> count = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Query> find = ArgumentCaptor.forClass(Query.class);
        verify(mongo).count(count.capture(), eq(User.class));
        verify(mongo).find(find.capture(), eq(User.class));
        assertEquals(0, count.getValue().getSkip());
        assertEquals(0, count.getValue().getLimit());
        assertEquals(2, find.getValue().getSkip());
        assertEquals(2, find.getValue().getLimit());
        assertEquals(count.getValue().getQueryObject(), find.getValue().getQueryObject());
        Document filter = count.getValue().getQueryObject();
        assertEquals(UserEnum.USER, filter.get("role"));
        assertEquals(UserStatus.ACTIVE, filter.get("status"));
        assertEquals(new Document("$ne", true), filter.get("locked"));
        Document firstTerm = (Document) ((List<?>) filter.get("$or")).getFirst();
        Pattern literal = (Pattern) firstTerm.get("fullName");
        assertTrue(literal.matcher("A.*").find());
        assertFalse(literal.matcher("anything").find());
        assertEquals(new Document("createdAt", -1).append("id", 1), find.getValue().getSortObject());
        assertEquals(1, find.getValue().getFieldsObject().get("email"));
        assertFalse(find.getValue().getFieldsObject().containsKey("password"));
        assertFalse(find.getValue().getFieldsObject().containsKey("otp"));
        String json = JsonMapper.builder().build().writeValueAsString(result);
        assertFalse(json.contains("password"));
        assertFalse(json.contains("otp"));
        assertFalse(json.contains("tokenVersion"));
    }

    @Test
    void defaultsReturnEmptyPageAndIncludeAllLockStates() {
        when(mongo.find(any(Query.class), eq(User.class))).thenReturn(List.of());
        var result = service.list(new AdminAccountSearchRequest());
        assertTrue(result.content().isEmpty());
        assertEquals(0, result.page());
        assertEquals(20, result.size());
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(User.class));
        assertTrue(query.getValue().getQueryObject().isEmpty());
    }

    @Test
    void invalidPaginationIsRejectedBeforeDatabaseAccess() {
        var request = new AdminAccountSearchRequest();
        request.setSize(101);
        assertThrows(jakarta.validation.ConstraintViolationException.class, () -> service.list(request));
        request.setSize(20);
        request.setPage(-1);
        assertThrows(jakarta.validation.ConstraintViolationException.class, () -> service.list(request));
        verifyNoInteractions(mongo);
    }
}
