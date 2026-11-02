package backend.service;

import backend.dto.review.*;
import backend.exception.*;
import backend.model.*;
import backend.model.Order;
import jakarta.validation.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.query.*;

import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReviewServiceTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private ValidatorFactory factory;
    private ReviewService service;
    private static final String ORDER = "cod_" + "a".repeat(64), ID = "rev_" + "b".repeat(64);
    private static final Instant NOW = Instant.parse("2026-10-05T00:00:00.123456Z");
    @BeforeEach void start() {
        factory = Validation.buildDefaultValidatorFactory();
        OrderTransactions transactions = mock(OrderTransactions.class);
        lenient().when(transactions.execute(any())).thenAnswer(call -> ((java.util.function.Function<org.springframework.data.mongodb.core.MongoOperations, ?>) call.getArgument(0)).apply(mongo));
        service = new ReviewService(mongo, Clock.fixed(NOW, ZoneOffset.UTC), factory.getValidator(), transactions);
    }
    @AfterEach void stop() { factory.close(); }

    @ParameterizedTest @ValueSource(ints = {0, 6, -1})
    void invalidRatingFailsBeforeDatabase(int rating) {
        assertThatThrownBy(() -> service.create("alice", ORDER, "p", new CreateReviewRequest(rating, null)))
                .isInstanceOf(ConstraintViolationException.class);
        verifyNoInteractions(mongo);
    }

    @ParameterizedTest @ValueSource(strings = {"nullRating", "longComment", "nullVersion", "negativeVersion", "blankReason", "longReason", "nullRequest"})
    void malformedBodiesFailBeforeDatabase(String kind) {
        assertThatThrownBy(() -> {
            switch (kind) {
                case "nullRating" -> service.create("alice", ORDER, "p", new CreateReviewRequest(null, null));
                case "longComment" -> service.create("alice", ORDER, "p", new CreateReviewRequest(5, "x".repeat(2001)));
                case "nullVersion" -> service.update("alice", ID, new UpdateReviewRequest(5, null, null));
                case "negativeVersion" -> service.update("alice", ID, new UpdateReviewRequest(5, null, -1L));
                case "blankReason" -> service.hide("admin", ID, new HideReviewRequest(0L, " "));
                case "longReason" -> service.hide("admin", ID, new HideReviewRequest(0L, "x".repeat(501)));
                default -> service.create("alice", ORDER, "p", null);
            }
        }).isInstanceOfAny(ConstraintViolationException.class, IllegalArgumentException.class);
        verifyNoInteractions(mongo);
    }

    @ParameterizedTest @ValueSource(strings = {"create", "update", "delete", "hide", "get", "mine"})
    void actorIsRequired(String kind) {
        assertThatThrownBy(() -> {
            switch (kind) {
                case "create" -> service.create(" ", ORDER, "p", new CreateReviewRequest(5, null));
                case "update" -> service.update(" ", ID, new UpdateReviewRequest(5, null, 0L));
                case "delete" -> service.delete(" ", ID, 0L);
                case "hide" -> service.hide(" ", ID, new HideReviewRequest(0L, "Spam"));
                case "get" -> service.getMine(" ", ID);
                default -> service.mine(" ", new ReviewSearchRequest());
            }
        }).isInstanceOf(org.springframework.security.authentication.BadCredentialsException.class);
        verifyNoInteractions(mongo);
    }

    @Test void createUsesOwnerSnapshotAndInsertWithStableIdAndMillisecondTimestamp() {
        Order order = Order.builder().userId("alice").schemaVersion(1).status(OrderStatus.COMPLETED).paymentStatus(PaymentStatus.PAID)
                .items(List.of(new OrderItemSnapshot("p", "Old name", null, 3, null, null))).build();
        when(mongo.findOne(any(Query.class), eq(Order.class))).thenReturn(order);
        when(mongo.insert(any(Review.class))).thenAnswer(call -> { Review r = call.getArgument(0); r.setVersion(0L); return r; });
        var dto = service.create("alice", ORDER, "p", new CreateReviewRequest(5, " Nice "));
        var again = service.create("alice", ORDER, "p", new CreateReviewRequest(1, null));
        assertThat(dto.id()).isEqualTo(again.id()).matches("rev_[0-9a-f]{64}");
        assertThat(dto.comment()).isEqualTo("Nice"); assertThat(dto.createdAt()).isEqualTo(Instant.parse("2026-10-05T00:00:00.123Z"));
        assertThat(dto.status()).isEqualTo(ReviewStatus.VISIBLE); assertThat(dto.userId()).isEqualTo("alice");
        var query = org.mockito.ArgumentCaptor.forClass(Query.class);
        verify(mongo, times(2)).findOne(query.capture(), eq(Order.class));
        assertThat(query.getValue().getQueryObject()).containsEntry("userId", "alice").containsEntry("schemaVersion", 1);
        verify(mongo, never()).save(any(Review.class)); verify(mongo, never()).findOne(any(), eq(Product.class));
    }

    @ParameterizedTest @ValueSource(strings = {"missing", "notCompleted", "unpaid", "absentItem", "nullItems", "alias"})
    void ineligiblePurchaseNeverWrites(String kind) {
        Order order = Order.builder().schemaVersion(1).userId("alice").status(OrderStatus.COMPLETED).paymentStatus(PaymentStatus.PAID)
                .items(List.of(new OrderItemSnapshot("p", "Name", null, 1, null, null))).build();
        if (kind.equals("notCompleted")) order.setStatus(OrderStatus.SHIPPING);
        if (kind.equals("unpaid")) order.setPaymentStatus(PaymentStatus.UNPAID);
        if (kind.equals("nullItems")) order.setItems(null);
        when(mongo.findOne(any(), eq(Order.class))).thenReturn(kind.equals("missing") ? null : order);
        assertThatThrownBy(() -> service.create("alice", ORDER,
                kind.equals("absentItem") ? "other" : kind.equals("alias") ? "P" : "p", new CreateReviewRequest(5, null)))
                .isInstanceOfAny(ResourceNotFoundException.class, ResourceConflictException.class);
        verify(mongo, never()).insert(any(Review.class));
    }

    @Test void editHiddenReviewOnlyChangesContentAndVersion() {
        Review r = review(); r.setStatus(ReviewStatus.HIDDEN); r.setHideReason("Spam"); r.setLastHiddenBy("admin");
        when(mongo.findOne(any(), eq(Review.class))).thenReturn(r);
        when(mongo.findAndModify(any(), any(), any(FindAndModifyOptions.class), eq(Review.class))).thenReturn(r);
        service.update("alice", ID, new UpdateReviewRequest(4, " ", 0L));
        var update = org.mockito.ArgumentCaptor.forClass(Update.class);
        var query = org.mockito.ArgumentCaptor.forClass(Query.class);
        verify(mongo).findAndModify(query.capture(), update.capture(), any(FindAndModifyOptions.class), eq(Review.class));
        assertThat(query.getValue().getQueryObject()).containsEntry("userId", "alice").containsEntry("version", 0L).containsEntry("deletedAt", null);
        var fields = update.getValue().getUpdateObject().get("$set", org.bson.Document.class);
        assertThat(fields).containsEntry("comment", null).containsEntry("rating", 4)
                .doesNotContainKeys("status", "userId", "orderId", "lastHiddenBy", "hideReason");
    }

    @ParameterizedTest @ValueSource(strings = {"edit", "hide", "delete"})
    void staleVersionOrLostCasNeverRetries(String kind) {
        when(mongo.findOne(any(), eq(Review.class))).thenReturn(review());
        assertThatThrownBy(() -> mutate(kind, 1L)).isInstanceOf(ResourceConflictException.class);
        verify(mongo, never()).findAndModify(any(), any(), any(FindAndModifyOptions.class), eq(Review.class));
        assertThatThrownBy(() -> mutate(kind, 0L)).isInstanceOf(ResourceConflictException.class);
        verify(mongo, times(1)).findAndModify(any(), any(), any(FindAndModifyOptions.class), eq(Review.class));
    }

    @Test void replayDeletionAndHideNeverRewritesAudit() {
        Review r = review(); r.setStatus(ReviewStatus.HIDDEN); r.setLastHiddenBy("first-admin");
        when(mongo.findOne(any(), eq(Review.class))).thenReturn(r);
        assertThat(service.hide("other-admin", ID, new HideReviewRequest(9L, "Other reason")).lastHiddenBy()).isEqualTo("first-admin");
        r.setDeletedAt(Instant.EPOCH); r.setDeletedBy("alice");
        service.delete("alice", ID, 9L);
        verify(mongo, never()).findAndModify(any(), any(), any(FindAndModifyOptions.class), eq(Review.class));
    }

    @ParameterizedTest @ValueSource(strings = {"edit", "hide"})
    void deletedReviewCannotBeEditedOrModerated(String kind) {
        Review r = review(); r.setDeletedAt(Instant.EPOCH);
        when(mongo.findOne(any(), eq(Review.class))).thenReturn(r);
        assertThatThrownBy(() -> mutate(kind, 0L)).isInstanceOf(ResourceConflictException.class);
        verify(mongo, never()).findAndModify(any(), any(), any(FindAndModifyOptions.class), eq(Review.class));
    }

    @ParameterizedTest @ValueSource(ints = {-1, 10001})
    void invalidPagingFailsBeforeDatabase(int page) {
        var request = new ReviewSearchRequest(); request.setPage(page);
        assertThatThrownBy(() -> service.publicList("p", request)).isInstanceOf(ConstraintViolationException.class);
        verifyNoInteractions(mongo);
    }

    private void mutate(String kind, long version) {
        switch (kind) {
            case "edit" -> service.update("alice", ID, new UpdateReviewRequest(4, null, version));
            case "hide" -> service.hide("admin", ID, new HideReviewRequest(version, "Spam"));
            default -> service.delete("alice", ID, version);
        }
    }
    private Review review() {
        return Review.builder().id(ID).schemaVersion(1).userId("alice").orderId(ORDER).productId("p")
                .version(0L).rating(5).status(ReviewStatus.VISIBLE).createdAt(Instant.EPOCH).updatedAt(Instant.EPOCH).build();
    }
}
