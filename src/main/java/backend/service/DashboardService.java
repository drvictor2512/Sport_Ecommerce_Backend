package backend.service;

import backend.dto.dashboard.*;
import backend.exception.ResourceConflictException;
import backend.model.Order;
import backend.model.OrderStatus;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationOperation;
import org.springframework.data.mongodb.core.aggregation.AggregationOptions;
import org.springframework.data.mongodb.core.query.BasicQuery;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class DashboardService {
    private static final Duration QUERY_TIMEOUT = Duration.ofSeconds(3);
    private static final List<String> MONEY = List.of("itemsTotal", "discountAmount", "shippingFee", "grandTotal");
    private final OrderTransactions transactions;
    private final Clock clock;
    private final Validator validator;
    public DashboardService(OrderTransactions transactions, Clock clock, Validator validator) {
        this.transactions = transactions; this.clock = clock; this.validator = validator;
    }

    public DashboardDTO get(DashboardRequest request) {
        if (request == null) throw new IllegalArgumentException("Thiếu khoảng thời gian dashboard");
        var violations = validator.validate(request);
        if (!violations.isEmpty()) throw new ConstraintViolationException(violations);
        Instant generatedAt = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        LocalDate today = generatedAt.atZone(ZoneOffset.UTC).toLocalDate(); // Never use the host timezone.
        LocalDate from = request.getFrom() == null ? today.minusDays(29) : request.getFrom();
        LocalDate to = request.getTo() == null ? today.plusDays(1) : request.getTo();
        return transactions.execute(ops -> read(ops, from, to, generatedAt, request.isAllTime()));
    }

    private DashboardDTO read(MongoOperations ops, LocalDate from, LocalDate to, Instant generatedAt, boolean allTime) {
        // Unknown completion dates cannot be safely assigned to any requested period. Fail closed globally.
        // Existing API writers guarantee exactly one COMPLETED event; this detects external/corrupt writes.
        Document invalidCompletion = completedScope().append("$expr", new Document("$not", List.of(validCompletion())));
        if (ops.exists(new BasicQuery(invalidCompletion).maxTime(QUERY_TIMEOUT), Order.class)) throw invalidData();

        Document range = new Document("$gte", Date.from(from.atStartOfDay(ZoneOffset.UTC).toInstant()))
                .append("$lt", Date.from(to.atStartOfDay(ZoneOffset.UTC).toInstant()));
        Document statusGroup = new Document("$group", new Document("_id", "$status").append("count", new Document("$sum", 1)));
        Document dayGroup = new Document("$group", new Document("_id", day("$createdAt")).append("count", new Document("$sum", 1)));
        Document facets = new Document("statuses", List.of(statusGroup)).append("days", List.of(dayGroup));
        Document createdScope = scope();
        if (!allTime) createdScope.append("createdAt", range);
        Document created = aggregate(ops, List.of(new Document("$match", createdScope),
                new Document("$facet", facets))).getFirst();

        Document eligible = completedScope();
        if (!allTime) eligible.append("history", new Document("$elemMatch",
                new Document("status", "COMPLETED").append("at", range)));
        Document group = new Document("_id", day(completionAt())).append("count", new Document("$sum", 1))
                .append("invalid", new Document("$sum", cond("$validMoney", 0, 1)));
        for (String field : MONEY) group.append(field, new Document("$sum", cond("$validMoney", "$" + field, new Decimal128(BigDecimal.ZERO))));
        List<Document> revenue = aggregate(ops, List.of(new Document("$match", eligible),
                new Document("$set", new Document("validMoney", validMoney())), new Document("$group", group)));

        Map<OrderStatus, Long> statuses = new EnumMap<>(OrderStatus.class);
        for (OrderStatus status : OrderStatus.values()) statuses.put(status, 0L);
        for (Document row : rows(created, "statuses")) {
            if (!(row.get("_id") instanceof String status)) throw invalidData();
            try { statuses.put(OrderStatus.valueOf(status), count(row, "count")); }
            catch (IllegalArgumentException | NullPointerException e) { throw invalidData(); }
        }
        Map<LocalDate, Long> createdDays = new HashMap<>();
        for (Document row : rows(created, "days")) createdDays.put(LocalDate.parse(row.getString("_id")), count(row, "count"));
        Map<LocalDate, Totals> revenueDays = new HashMap<>();
        for (Document row : revenue) {
            if (count(row, "invalid") != 0) throw invalidData();
            revenueDays.put(LocalDate.parse(row.getString("_id")), new Totals(count(row, "count"),
                    money(row, "itemsTotal"), money(row, "discountAmount"), money(row, "shippingFee"), money(row, "grandTotal")));
        }
        // All-time can span years: keep days with activity instead of allocating years of zero rows.
        SortedSet<LocalDate> dates = new TreeSet<>();
        if (allTime) {
            dates.addAll(createdDays.keySet());
            dates.addAll(revenueDays.keySet());
            if (dates.isEmpty()) dates.add(generatedAt.atZone(ZoneOffset.UTC).toLocalDate());
            from = dates.first();
            to = dates.last().plusDays(1);
        } else {
            for (LocalDate date = from; date.isBefore(to); date = date.plusDays(1)) dates.add(date);
        }
        List<DashboardDailyDTO> daily = new ArrayList<>(); Totals total = Totals.ZERO; long createdCount = 0;
        for (LocalDate date : dates) {
            long dayCount = createdDays.getOrDefault(date, 0L); createdCount += dayCount;
            Totals dayRevenue = revenueDays.getOrDefault(date, Totals.ZERO); total = total.add(dayRevenue);
            daily.add(new DashboardDailyDTO(date, dayCount, dayRevenue.dto()));
        }
        return new DashboardDTO(from, to, "UTC", "VND", generatedAt, createdCount,
                Collections.unmodifiableMap(statuses), total.dto(), List.copyOf(daily));
    }

    private List<Document> aggregate(MongoOperations ops, List<Document> pipeline) {
        List<AggregationOperation> stages = pipeline.stream().map(stage -> (AggregationOperation) context -> stage).toList();
        return ops.aggregate(Aggregation.newAggregation(stages).withOptions(AggregationOptions.builder().maxTime(QUERY_TIMEOUT).build()),
                Order.class, Document.class).getMappedResults();
    }
    private Document scope() { return new Document("schemaVersion", 1).append("currency", "VND"); }
    private Document completedScope() { return scope().append("status", "COMPLETED").append("paymentStatus", "PAID"); }
    private Document completionEvents() {
        return new Document("$filter", new Document("input", cond(new Document("$isArray", "$history"), "$history", List.of()))
                .append("as", "event").append("cond", new Document("$eq", List.of("$$event.status", "COMPLETED"))));
    }
    private Document completionAt() {
        return new Document("$let", new Document("vars", new Document("events", completionEvents()))
                .append("in", new Document("$arrayElemAt", List.of("$$events.at", 0))));
    }
    private Document validCompletion() {
        return new Document("$and", List.of(new Document("$eq", List.of(new Document("$size", completionEvents()), 1)),
                new Document("$eq", List.of(new Document("$type", completionAt()), "date"))));
    }
    private Document validMoney() {
        List<Document> types = new ArrayList<>(), finite = new ArrayList<>(), rules = new ArrayList<>();
        for (String field : MONEY) {
            types.add(new Document("$eq", List.of(new Document("$type", "$" + field), "decimal")));
            finite.add(new Document("$not", List.of(new Document("$in", List.of(new Document("$toString", "$" + field),
                    List.of("NaN", "Infinity", "-Infinity"))))));
            rules.add(new Document("$gte", List.of("$" + field, 0)));
            rules.add(new Document("$eq", List.of(new Document("$mod", List.of("$" + field, 1)), 0)));
        }
        rules.add(new Document("$gt", List.of("$itemsTotal", 0)));
        rules.add(new Document("$lte", List.of("$discountAmount", "$itemsTotal")));
        rules.add(new Document("$eq", List.of(new Document("$add", List.of(
                new Document("$subtract", List.of("$itemsTotal", "$discountAmount")), "$shippingFee")), "$grandTotal")));
        // $cond avoids arithmetic on strings/missing fields. Invalid rows never silently contribute zero revenue.
        return cond(new Document("$and", types), cond(new Document("$and", finite), new Document("$and", rules), false), false);
    }
    private Document day(Object date) {
        return new Document("$dateToString", new Document("format", "%Y-%m-%d").append("date", date).append("timezone", "UTC"));
    }
    private Document cond(Object condition, Object yes, Object no) { return new Document("$cond", List.of(condition, yes, no)); }
    private List<Document> rows(Document result, String field) { return result.getList(field, Document.class); }
    private long count(Document row, String field) { return ((Number) row.get(field)).longValue(); }
    private BigDecimal money(Document row, String field) { return row.get(field, Decimal128.class).bigDecimalValue().setScale(0); }
    private ResourceConflictException invalidData() {
        return new ResourceConflictException("Dữ liệu đơn hàng cần đối soát thời điểm hoàn tất, trạng thái hoặc số tiền trước khi thống kê");
    }
    private record Totals(long count, BigDecimal items, BigDecimal discount, BigDecimal shipping, BigDecimal collected) {
        private static final Totals ZERO = new Totals(0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        Totals add(Totals other) { return new Totals(count + other.count, items.add(other.items), discount.add(other.discount), shipping.add(other.shipping), collected.add(other.collected)); }
        DashboardRevenueDTO dto() {
            return new DashboardRevenueDTO(count, items, discount, items.subtract(discount), shipping, collected,
                    count == 0 ? null : collected.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP));
        }
    }
}
