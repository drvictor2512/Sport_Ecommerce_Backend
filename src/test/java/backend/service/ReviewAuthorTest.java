package backend.service;

import backend.dto.review.*;
import backend.model.*;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Clock;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReviewAuthorTest {
    private MongoTemplate mongo;
    private ReviewService service;

    @BeforeEach
    void setUp() {
        mongo = mock(MongoTemplate.class);
        Validator validator = mock(Validator.class);
        when(validator.validate(any())).thenReturn(Set.of());
        service = new ReviewService(mongo, Clock.systemUTC(), validator, mock(OrderTransactions.class));
        when(mongo.findOne(any(Query.class), eq(Product.class)))
                .thenReturn(Product.builder().id("ball").status(ProductStatus.ACTIVE).build());
    }

    @Test
    void publicReviewsResolveEachAuthorsNameWithoutExposingPrivateAccountFields() {
        var first = Review.builder().id("r1").userId("buyer1").rating(5).build();
        var second = Review.builder().id("r2").userId("buyer2").rating(4).build();
        when(mongo.find(any(Query.class), eq(Review.class))).thenReturn(List.of(first, second));
        when(mongo.count(any(Query.class), eq(Review.class))).thenReturn(2L);
        when(mongo.find(any(Query.class), eq(User.class))).thenReturn(List.of(
                User.builder().id("buyer2").fullName("Le B").email("private@example.com").build(),
                User.builder().id("buyer1").fullName("  Nguyen A  ").build()));
        var result = service.publicList("ball", new ReviewSearchRequest());
        assertEquals(List.of("Nguyen A", "Le B"), result.content().stream().map(PublicReviewDTO::authorName).toList());
        var usersQuery = ArgumentCaptor.forClass(Query.class);
        verify(mongo, times(1)).find(usersQuery.capture(), eq(User.class));
        assertEquals(1, usersQuery.getValue().getFieldsObject().get("fullName"));
        var publicFields = Arrays.stream(PublicReviewDTO.class.getRecordComponents()).map(c -> c.getName()).toList();
        assertTrue(Collections.disjoint(publicFields, List.of("email", "phone", "address", "userId", "orderId", "password")));
    }

    @Test
    void oldReviewsUseCurrentAccountNameAndHandleMissingOrUnnamedAccounts() {
        when(mongo.find(any(Query.class), eq(Review.class))).thenReturn(List.of(
                Review.builder().id("r1").userId("exists").rating(5).build(),
                Review.builder().id("r2").userId("missing").rating(5).build()));
        when(mongo.count(any(Query.class), eq(Review.class))).thenReturn(2L);
        when(mongo.find(any(Query.class), eq(User.class))).thenReturn(List.of(User.builder().id("exists").fullName(" ").build()));
        var result = service.publicList("ball", new ReviewSearchRequest());
        assertEquals("Người dùng chưa cập nhật tên", result.content().getFirst().authorName());
        assertEquals("Tài khoản không còn tồn tại", result.content().getLast().authorName());
    }

    @Test
    void ownReviewsAlsoIncludeTheAuthorName() {
        when(mongo.find(any(Query.class), eq(Review.class))).thenReturn(List.of(
                Review.builder().id("r1").userId("buyer").rating(5).build()));
        when(mongo.count(any(Query.class), eq(Review.class))).thenReturn(1L);
        when(mongo.find(any(Query.class), eq(User.class))).thenReturn(List.of(User.builder().id("buyer").fullName("Buyer Name").build()));
        var result = service.mine("buyer", new ReviewSearchRequest());
        assertEquals("Buyer Name", result.content().getFirst().authorName());
    }
}
