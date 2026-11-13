package backend.service;

import backend.dto.dashboard.DashboardRequest;
import backend.exception.ResourceConflictException;
import backend.model.Order;
import jakarta.validation.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.aggregation.*;
import org.springframework.data.mongodb.core.query.Query;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DashboardServiceTest {
    private final OrderTransactions transactions = mock(OrderTransactions.class);
    private final MongoOperations ops = mock(MongoOperations.class);
    private ValidatorFactory factory;
    private DashboardService dashboard;
    @BeforeEach void start() {
        factory = Validation.buildDefaultValidatorFactory();
        // UTC date must not change merely because a Clock was configured with a non-UTC zone.
        dashboard = new DashboardService(transactions, Clock.fixed(Instant.parse("2026-10-05T23:00:00.123456Z"), ZoneOffset.ofHours(7)), factory.getValidator());
        lenient().when(transactions.execute(any())).thenAnswer(call -> ((Function<MongoOperations, ?>) call.getArgument(0)).apply(ops));
        lenient().when(ops.aggregate(any(Aggregation.class), eq(Order.class), eq(Document.class)))
                .thenReturn(new AggregationResults<>(List.of(new Document("statuses", List.of()).append("days", List.of())), new Document()))
                .thenReturn(new AggregationResults<>(List.of(), new Document()));
    }
    @AfterEach void close() { factory.close(); }
    @Test void defaultRangeIsThirtyUtcDaysAndEmptyDaysAreFilledWithoutFakeZeroAverage() {
        var dto = dashboard.get(new DashboardRequest());
        assertThat(dto.from()).isEqualTo(LocalDate.of(2026, 9, 6)); assertThat(dto.toExclusive()).isEqualTo(LocalDate.of(2026, 10, 6));
        assertThat(dto.timeZone()).isEqualTo("UTC"); assertThat(dto.currency()).isEqualTo("VND");
        assertThat(dto.generatedAt()).isEqualTo(Instant.parse("2026-10-05T23:00:00.123Z"));
        assertThat(dto.daily()).hasSize(30); assertThat(dto.daily()).allSatisfy(day -> { assertThat(day.createdOrderCount()).isZero(); assertThat(day.revenue().averageOrderValue()).isNull(); });
        assertThat(dto.createdOrdersByCurrentStatus()).hasSize(5).allSatisfy((status, count) -> assertThat(count).isZero());
        verify(transactions).execute(any()); verify(ops, never()).insert(any(Object.class)); verify(ops, never()).save(any(Object.class));
    }
    @ParameterizedTest @ValueSource(strings = {"missingFrom", "missingTo", "equal", "reversed", "tooLong", "yearZero", "tooBigYear"})
    void invalidRangeNeverStartsDatabaseTransaction(String kind) {
        var request = new DashboardRequest(); request.setFrom(LocalDate.of(2026, 1, 1)); request.setTo(LocalDate.of(2026, 1, 2));
        switch (kind) { case "missingFrom" -> request.setFrom(null); case "missingTo" -> request.setTo(null); case "equal" -> request.setTo(request.getFrom());
            case "reversed" -> request.setTo(request.getFrom().minusDays(1)); case "tooLong" -> request.setTo(request.getFrom().plusDays(367));
            case "yearZero" -> { request.setFrom(LocalDate.of(0, 1, 1)); request.setTo(LocalDate.of(0, 1, 2)); }
            default -> { request.setFrom(LocalDate.of(10000, 1, 1)); request.setTo(LocalDate.of(10000, 1, 2)); } }
        assertThatThrownBy(() -> dashboard.get(request)).isInstanceOf(ConstraintViolationException.class); verifyNoInteractions(transactions, ops);
    }
    @Test void nullQueryIs400WithoutDatabaseAccess() {
        assertThatThrownBy(() -> dashboard.get(null)).isInstanceOf(IllegalArgumentException.class); verifyNoInteractions(transactions, ops);
    }
    @Test void allTimeIncludesOrdersOlderThanOneYearAndDoesNotFilterDates() {
        when(ops.aggregate(any(Aggregation.class), eq(Order.class), eq(Document.class)))
                .thenReturn(new AggregationResults<>(List.of(new Document("statuses", List.of(new Document("_id", "PENDING").append("count", 1)))
                        .append("days", List.of(new Document("_id", "2020-01-01").append("count", 1)))), new Document()))
                .thenReturn(new AggregationResults<>(List.of(), new Document()));
        var request = new DashboardRequest(); request.setAllTime(true);
        var result = dashboard.get(request);
        assertThat(result.createdOrderCount()).isEqualTo(1);
        assertThat(result.from()).isEqualTo(LocalDate.of(2020, 1, 1));
        assertThat(result.daily()).hasSize(1);
        var pipelines = org.mockito.ArgumentCaptor.forClass(Aggregation.class);
        verify(ops, times(2)).aggregate(pipelines.capture(), eq(Order.class), eq(Document.class));
        for (var pipeline : pipelines.getAllValues()) {
            var match = pipeline.toPipeline(Aggregation.DEFAULT_CONTEXT).getFirst().get("$match", Document.class);
            assertThat(match).doesNotContainKeys("createdAt", "history");
        }
    }
    @Test void allTimeEmptyDatabaseReturnsOneZeroDay() {
        var request = new DashboardRequest(); request.setAllTime(true);
        var result = dashboard.get(request);
        assertThat(result.from()).isEqualTo(LocalDate.of(2026, 10, 5));
        assertThat(result.daily()).hasSize(1);
        assertThat(result.createdOrderCount()).isZero();
    }
    @Test void allTimeCannotBeCombinedWithDateFilters() {
        var request = new DashboardRequest(); request.setAllTime(true); request.setFrom(LocalDate.of(2026, 1, 1));
        assertThatThrownBy(() -> dashboard.get(request)).isInstanceOf(ConstraintViolationException.class);
        verifyNoInteractions(transactions, ops);
    }
    @Test void ambiguousOrMissingCompletionFailsClosedBeforeAggregation() {
        when(ops.exists(any(Query.class), eq(Order.class))).thenReturn(true);
        assertThatThrownBy(() -> dashboard.get(new DashboardRequest())).isInstanceOf(ResourceConflictException.class);
        verify(ops, never()).aggregate(any(Aggregation.class), eq(Order.class), eq(Document.class));
    }
}
