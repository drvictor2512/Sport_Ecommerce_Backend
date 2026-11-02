package backend.service;

import backend.util.ActorValidation;
import backend.dto.common.PageResponse;
import backend.dto.review.*;
import backend.exception.ResourceConflictException;
import backend.exception.ResourceNotFoundException;
import backend.model.*;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.bson.Document;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.aggregation.*;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.BiFunction;

@Service
public class ReviewService {
    private final MongoTemplate mongo;
    private final Clock clock;
    private final Validator validator;
    private final OrderTransactions transactions;
    private static final Duration QUERY_TIMEOUT = Duration.ofSeconds(3);

    public ReviewService(MongoTemplate mongo, Clock clock, Validator validator, OrderTransactions transactions) {
        this.mongo = mongo;
        this.clock = clock;
        this.validator = validator;
        this.transactions = transactions;
    }

    public ReviewDTO create(String actor, String orderId, String productId, CreateReviewRequest request) {
        requireActor(actor);
        validate(request);
        requireProductId(productId);
        if (orderId == null || !orderId.matches("(?:cod|vnp)_[0-9a-f]{64}"))
            throw missingOrder();
        Order order = mongo.findOne(
                query(Criteria.where("id").is(orderId).and("schemaVersion").is(1).and("userId").is(actor)),
                Order.class);
        if (order == null)
            throw missingOrder(); // ADMIN also cannot write a review on another buyer's behalf.
        if (order.getStatus() != OrderStatus.COMPLETED || order.getPaymentStatus() != PaymentStatus.PAID)
            throw conflict("Chỉ được đánh giá đơn đã hoàn tất và thanh toán");
        if (order.getItems() == null || order.getItems().stream().filter(Objects::nonNull)
                .noneMatch(item -> productId.equals(item.productId())))
            throw missingOrder();
        // Completed paid COD/VNPay orders are terminal in OrderService. No mutable catalog
        // eligibility or counter is written here.
        // Exact snapshot IDs prevent ObjectId aliases from creating multiple keys for
        // the same purchased item.
        Instant now = now();
        Review review = Review.builder().id(reviewId(orderId, productId)).schemaVersion(1).orderId(orderId)
                .productId(productId).userId(actor).rating(request.rating()).comment(text(request.comment()))
                .status(ReviewStatus.VISIBLE).createdAt(now).updatedAt(now).build();
        // Always insert: the existing unique _id also covers hidden/deleted tombstones.
        // Never upsert/recreate.
        return toDto(mongo.insert(review));
    }

    public ReviewDTO getMine(String actor, String id) {
        requireActor(actor);
        return toDto(load(id, actor));
    }

    public PageResponse<ReviewDTO> mine(String actor, ReviewSearchRequest request) {
        requireActor(actor);
        validate(request);
        return page(Criteria.where("schemaVersion").is(1).and("userId").is(actor), request, ReviewDTO::from);
    }

    public PageResponse<ReviewDTO> adminList(AdminReviewSearchRequest request) {
        validate(request);
        Criteria filter = Criteria.where("schemaVersion").is(1);
        if (request.getStatus() != null)
            filter.and("status").is(request.getStatus());
        if (!request.isIncludeDeleted())
            filter.and("deletedAt").is(null);
        return page(filter, request, ReviewDTO::from);
    }

    public ReviewDTO update(String actor, String id, UpdateReviewRequest request) {
        requireActor(actor);
        validate(request);
        Review current = load(id, actor);
        if (current.getDeletedAt() != null)
            throw conflict("Review đã xóa; không thể cập nhật");
        requireVersion(current, request.version());
        // A partial-field CAS preserves moderation and purchase linkage. Editing hidden
        // content never unhides it.
        return change(current, new Update().set("rating", request.rating()).set("comment", text(request.comment())));
    }

    public void delete(String actor, String id, Long version) {
        requireActor(actor);
        requireVersionInput(version);
        Review current = load(id, actor);
        if (current.getDeletedAt() != null)
            return; // Replay keeps the original deletion metadata, even with the pre-delete version.
        requireVersion(current, version);
        change(current, new Update().set("deletedAt", now()).set("deletedBy", actor));
    }

    public ReviewDTO hide(String actor, String id, HideReviewRequest request) {
        ActorValidation.requireActor(actor);
        validate(request);
        Review current = load(id, null); // Called only through the ADMIN-protected namespace.
        if (current.getDeletedAt() != null)
            throw conflict("Review đã xóa; không thể ẩn");
        if (current.getStatus() == ReviewStatus.HIDDEN)
            return toDto(current); // Preserve moderation metadata on replay.
        requireVersion(current, request.version());
        return moderate(current, actor, request.reason().trim(), false);
    }

    public ReviewDTO unhide(String actor, String id, UnhideReviewRequest request) {
        ActorValidation.requireActor(actor);
        validate(request);
        Review current = load(id, null);
        if (current.getDeletedAt() != null)
            throw conflict("Review đã xóa; không thể hiện lại");
        if (current.getStatus() == ReviewStatus.VISIBLE)
            return toDto(current);
        requireVersion(current, request.version());
        return moderate(current, actor, request.reason().trim(), true);
    }

    private ReviewDTO moderate(Review current, String actor, String reason, boolean unhide) {
        return transactions.execute(ops -> {
            Instant time = now();
            Update fields = new Update().set("status", unhide ? ReviewStatus.VISIBLE : ReviewStatus.HIDDEN);
            if (unhide)
                fields.set("lastUnhiddenAt", time).set("lastUnhiddenBy", actor).set("unhideReason", reason);
            else
                fields.set("lastHiddenAt", time).set("lastHiddenBy", actor).set("hideReason", reason);
            Review saved = change(ops, current, fields);

            return toDto(saved);
        });
    }

    public PageResponse<PublicReviewDTO> publicList(String productId, ReviewSearchRequest request) {
        validate(request);
        requirePublicProduct(productId);
        return page(publicFilter(productId), request,
                (r, name) -> new PublicReviewDTO(r.getId(), r.getRating(), r.getComment(), true, r.getCreatedAt(),
                        r.getUpdatedAt(), name));
    }

    public ReviewSummaryDTO summary(String productId) {
        requirePublicProduct(productId);
        GroupOperation group = Aggregation.group().count().as("count").sum("rating").as("sum");
        for (int rating = 1; rating <= 5; rating++)
            group = group.sum(ConditionalOperators.when(Criteria.where("rating").is(rating)).then(1).otherwise(0))
                    .as("star" + rating);
        var aggregation = Aggregation.newAggregation(Aggregation.match(publicFilter(productId)), group)
                .withOptions(AggregationOptions.builder().maxTime(QUERY_TIMEOUT).build());
        Document result = mongo.aggregate(aggregation, Review.class, Document.class).getUniqueMappedResult();
        Map<Integer, Long> counts = new LinkedHashMap<>();
        for (int rating = 1; rating <= 5; rating++)
            counts.put(rating, result == null ? 0L : number(result, "star" + rating));
        long count = result == null ? 0 : number(result, "count");
        BigDecimal average = count == 0 ? null
                : BigDecimal.valueOf(number(result, "sum"))
                        .divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
        return new ReviewSummaryDTO(count, average, Collections.unmodifiableMap(counts));
    }

    private ReviewDTO change(Review current, Update fields) {
        return toDto(change(mongo, current, fields));
    }

    private Review change(MongoOperations ops, Review current, Update fields) {
        Review saved = ops.findAndModify(query(Criteria.where("id").is(current.getId()).and("schemaVersion").is(1)
                .and("userId").is(current.getUserId()).and("version").is(current.getVersion()).and("deletedAt")
                .is(null)),
                fields.inc("version", 1).set("updatedAt", now()), FindAndModifyOptions.options().returnNew(true),
                Review.class);
        if (saved == null)
            throw conflict("Review đã thay đổi; hãy tải lại trước khi cập nhật");
        return saved;
    }

    private Review load(String id, String actor) {
        if (id == null || !id.matches("rev_[0-9a-f]{64}"))
            throw missingReview();
        Criteria filter = Criteria.where("id").is(id).and("schemaVersion").is(1);
        if (actor != null)
            filter.and("userId").is(actor);
        Review review = mongo.findOne(query(filter), Review.class);
        if (review == null)
            throw missingReview();
        if (review.getVersion() == null || review.getVersion() < 0 || review.getStatus() == null)
            throw conflict("Dữ liệu review không hợp lệ; cần đối soát");
        return review;
    }

    private <T> PageResponse<T> page(Criteria filter, ReviewSearchRequest request, BiFunction<Review, String, T> convert) {
        if (request.getRating() != null)
            filter.and("rating").is(request.getRating());
        var pageable = request.pageable();
        long total = mongo.count(query(filter), Review.class);
        List<Review> reviews = mongo.find(query(filter).with(pageable), Review.class);
        Set<String> userIds = new HashSet<>();
        reviews.forEach(review -> { if (review.getUserId() != null) userIds.add(review.getUserId()); });
        Map<String, String> names = new HashMap<>();
        if (!userIds.isEmpty()) {
            Query users = query(Criteria.where("id").in(userIds));
            users.fields().include("fullName");
            mongo.find(users, User.class).forEach(user -> names.put(user.getId(), displayName(user)));
        }
        List<T> content = reviews.stream().map(review -> convert.apply(review,
                names.getOrDefault(review.getUserId(), "Tài khoản không còn tồn tại"))).toList();
        return PageResponse.from(new PageImpl<>(content, pageable, total));
    }

    private ReviewDTO toDto(Review review) {
        Query userQuery = query(Criteria.where("id").is(review.getUserId()));
        userQuery.fields().include("fullName");
        return ReviewDTO.from(review, displayName(mongo.findOne(userQuery, User.class)));
    }

    private String displayName(User user) {
        if (user == null) return "Tài khoản không còn tồn tại";
        return user.getFullName() == null || user.getFullName().isBlank()
                ? "Người dùng chưa cập nhật tên" : user.getFullName().trim();
    }

    private void requirePublicProduct(String id) {
        requireProductId(id);
        Product product = mongo.findOne(query(Criteria.where("id").is(id).and("deletedAt").is(null)
                .and("status").in(ProductStatus.ACTIVE, ProductStatus.OUT_OF_STOCK)), Product.class);
        if (product == null || !id.equals(product.getId()))
            throw new ResourceNotFoundException("Không tìm thấy sản phẩm");
    }

    private Criteria publicFilter(String productId) {
        return Criteria.where("schemaVersion").is(1).and("productId").is(productId)
                .and("status").is(ReviewStatus.VISIBLE).and("deletedAt").is(null);
    }

    private Query query(Criteria criteria) {
        return Query.query(criteria).maxTime(QUERY_TIMEOUT);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }

    private void validate(Object request) {
        if (request == null)
            throw new IllegalArgumentException("Thiếu dữ liệu đầu vào");
        var violations = validator.validate(request);
        if (!violations.isEmpty())
            throw new ConstraintViolationException(violations);
    }

    private void requireProductId(String id) {
        if (id == null || !id.matches("\\S{1,100}"))
            throw new IllegalArgumentException("productId phải từ 1–100 ký tự, không có khoảng trắng");
    }

    private void requireVersionInput(Long version) {
        if (version == null || version < 0)
            throw new IllegalArgumentException("Version review bắt buộc và không âm");
    }

    private void requireVersion(Review review, Long expected) {
        requireVersionInput(expected);
        if (!expected.equals(review.getVersion()))
            throw conflict("Review đã thay đổi; hãy tải lại trước khi cập nhật");
    }

    private void requireActor(String actor) {
        if (actor == null || actor.isBlank())
            throw new BadCredentialsException("Không xác định được người dùng");
    }

    private String text(String comment) {
        return comment == null || comment.isBlank() ? null : comment.trim();
    }

    private long number(Document document, String field) {
        return ((Number) document.get(field)).longValue();
    }

    private ResourceNotFoundException missingOrder() {
        return new ResourceNotFoundException("Không tìm thấy đơn hàng hoặc sản phẩm trong đơn của bạn");
    }

    private ResourceNotFoundException missingReview() {
        return new ResourceNotFoundException("Không tìm thấy review của bạn");
    }

    private ResourceConflictException conflict(String message) {
        return new ResourceConflictException(message);
    }

    private String reviewId(String orderId, String productId) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String part : List.of(orderId, productId)) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
                digest.update(bytes);
            }
            return "rev_" + HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
