package backend.service;

import backend.configure.VnpayProperties;
import backend.dto.common.PageResponse;
import backend.dto.order.*;
import backend.exception.*;
import backend.model.*;
import backend.util.CatalogText;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.*;
import java.util.*;
import java.util.function.BiConsumer;

@Service
public class OrderService {
    public record CheckoutResult(OrderDTO order, boolean replayed) {}
    private final MongoTemplate template;
    private final OrderTransactions transactions;
    private final CouponService coupons;
    private final Clock clock;
    private final Validator validator;
    private final BigDecimal shippingFee;
    private final VnpayProperties vnpay;

    public OrderService(MongoTemplate template, OrderTransactions transactions, CouponService coupons, Clock clock,
                        Validator validator, @Value("${app.checkout.shipping-fee-vnd:30000}") BigDecimal shippingFee,
                        VnpayProperties vnpay) {
        this.template = template; this.transactions = transactions; this.coupons = coupons;
        this.clock = clock; this.validator = validator; this.vnpay = vnpay;
        if (shippingFee == null || shippingFee.signum() < 0 || shippingFee.stripTrailingZeros().scale() > 0
                || shippingFee.compareTo(new BigDecimal("999999999999999")) > 0)
            throw new IllegalArgumentException("Phí ship phải là VND nguyên không âm, tối đa 15 chữ số");
        this.shippingFee = shippingFee.setScale(0);
    }

    public CheckoutResult checkout(String userId, String key, CheckoutRequest request) {
        requireUser(userId);
        if (key == null || !key.matches("[A-Za-z0-9._:-]{1,100}"))
            throw new IllegalArgumentException("Idempotency-Key bắt buộc, 1–100 ký tự ASCII chữ/số/._:-");
        if (request == null) throw new IllegalArgumentException("Thiếu thông tin checkout");
        var violations = validator.validate(request);
        if (!violations.isEmpty()) throw new ConstraintViolationException(violations);
        ShippingRecipient recipient = request.recipient().normalized();
        String code = request.couponCode() == null || request.couponCode().isBlank() ? null : CatalogText.couponCode(request.couponCode());
        String id = "cod_" + digest(userId, key);
        String hash = digest(request.cartVersion().toString(), recipient.name(), recipient.phone(), recipient.address(), code == null ? "" : code);
        try {
            return transactions.execute(ops -> checkout(ops, userId, key, id, hash, recipient, code, request.cartVersion(), "COD", (session, order) -> {}));
        } catch (DuplicateKeyException e) {
            // A competing identical key can win after our snapshot. Resolve in a fresh primary transaction.
            return transactions.execute(ops -> {
                Order existing = find(ops, id);
                if (existing == null) throw conflict("Checkout đang tranh chấp; hãy gửi lại cùng Idempotency-Key");
                return replay(existing, userId, key, hash);
            });
        }
    }

    // Payment creation uses these SAME session-bound resource writes, never a nested transaction.
    CheckoutResult checkoutOnline(MongoOperations ops, String userId, String key, CheckoutRequest request,
                                  BiConsumer<MongoOperations, Order> createPayment) {
        requireUser(userId);
        if (key == null || !key.matches("[A-Za-z0-9._:-]{1,100}"))
            throw new IllegalArgumentException("Idempotency-Key bắt buộc, 1–100 ký tự ASCII chữ/số/._:-");
        if (request == null) throw new IllegalArgumentException("Thiếu thông tin checkout");
        var violations = validator.validate(request);
        if (!violations.isEmpty()) throw new ConstraintViolationException(violations);
        ShippingRecipient recipient = request.recipient().normalized();
        String code = request.couponCode() == null || request.couponCode().isBlank() ? null : CatalogText.couponCode(request.couponCode());
        String hash = digest(request.cartVersion().toString(), recipient.name(), recipient.phone(), recipient.address(), code == null ? "" : code);
        return checkout(ops, userId, key, "vnp_" + digest(userId, key), hash, recipient, code,
                request.cartVersion(), "VNPAY", createPayment);
    }

    private CheckoutResult checkout(MongoOperations ops, String userId, String key, String id, String hash,
                                    ShippingRecipient recipient, String code, long cartVersion, String method,
                                    BiConsumer<MongoOperations, Order> createPayment) {
        Order existing = find(ops, id);
        if (existing != null) return replay(existing, userId, key, hash);
        Cart cart = ops.findById(userId, Cart.class);
        validateCart(cart, userId, cartVersion);
        Instant now = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        List<OrderDetail> items = new ArrayList<>();
        Map<String, Product> products = new TreeMap<>(); // Consistent write order reduces transaction contention.
        for (Product product : ops.find(Query.query(Criteria.where("id").in(cart.getItems().stream().map(CartItem::productId).toList())), Product.class))
            products.put(product.getId(), product);
        BigDecimal total = BigDecimal.ZERO;
        for (CartItem item : cart.getItems()) {
            Product p = products.get(item.productId());
            if (p == null || p.getDeletedAt() != null || p.getStatus() != ProductStatus.ACTIVE || p.getVersion() == null
                    || p.getStockQuantity() < item.quantity()) throw conflict("Sản phẩm không khả dụng hoặc thiếu kho: " + item.productId());
            BigDecimal price = p.getPrice();
            if (price == null || price.signum() <= 0 || price.stripTrailingZeros().scale() > 0
                    || price.compareTo(new BigDecimal("999999999999999")) > 0)
                throw conflict("Giá bán phải là VND nguyên đồng hợp lệ: " + item.productId());
            price = price.setScale(0);
            BigDecimal subtotal = price.multiply(BigDecimal.valueOf(item.quantity()));
            String image = p.getImageUrls() == null || p.getImageUrls().isEmpty() ? null : p.getImageUrls().getFirst();
            items.add(new OrderDetail(p.getId(), p.getName(), image, item.quantity(), price, subtotal));
            total = total.add(subtotal);
        }
        Coupon coupon = code == null ? null : ops.findOne(Query.query(Criteria.where("codeKey").is(code)), Coupon.class);
        BigDecimal discount = BigDecimal.ZERO;
        if (code != null) {
            if (coupon == null || coupon.getVersion() == null) throw new CouponNotApplicableException("Mã giảm giá không khả dụng");
            discount = coupons.checkoutDiscount(coupon, total, LocalDateTime.ofInstant(now, ZoneOffset.UTC));
        }
        Order order = Order.builder().id(id).orderCode(method + "-" + id.substring(4)).schemaVersion(1)
                .userId(userId).idempotencyKey(key).requestHash(hash).cartVersion(cartVersion)
                .currency("VND").paymentMethod(method).paymentStatus(PaymentStatus.UNPAID).status(OrderStatus.PENDING)
                .recipient(recipient).shippingAddress(recipient.address()).items(items)
                .couponId(coupon == null ? null : coupon.getId()).coupon(coupon == null ? null : OrderCouponSnapshot.from(coupon))
                .itemsTotal(total).discountAmount(discount).shippingFee(shippingFee).grandTotal(total.subtract(discount).add(shippingFee))
                .createdAt(now).updatedAt(now).history(List.of(new OrderStatusEvent(OrderStatus.PENDING, userId, now))).build();
        createPayment.accept(ops, order); // Validation/payment insert rolls back with order/resources.
        // Deterministic _ids provide idempotency without requiring a new startup index migration.
        ops.insert(order);
        for (OrderDetail item : items.stream().sorted(Comparator.comparing(OrderDetail::productId)).toList()) {
            Product product = products.get(item.productId());
            Criteria condition = Criteria.where("id").is(item.productId()).and("version").is(product.getVersion())
                    .and("status").is(ProductStatus.ACTIVE).and("deletedAt").is(null).and("stockQuantity").gte(item.quantity());
            matched(ops.updateFirst(Query.query(condition), new Update().inc("stockQuantity", -item.quantity())
                    .inc("version", 1).set("updatedAt", utc(now)), Product.class).getMatchedCount());
        }
        if (coupon != null) {
            if (coupon.getUsedCount() == Integer.MAX_VALUE) throw conflict("Bộ đếm coupon đã đạt giới hạn");
            Criteria condition = Criteria.where("id").is(coupon.getId()).and("version").is(coupon.getVersion())
                    .and("usedCount").is(coupon.getUsedCount()).and("status").is(CouponStatus.ACTIVE)
                    .and("startDate").lte(utc(now)).and("endDate").gte(utc(now));
            if (coupon.getUsageLimit() > 0) condition.and("usageLimit").gt(coupon.getUsedCount());
            matched(ops.updateFirst(Query.query(condition), new Update().inc("usedCount", 1).inc("version", 1)
                    .set("hasBeenUsed", true).set("updatedAt", utc(now)), Coupon.class).getMatchedCount());
        }
        matched(ops.updateFirst(Query.query(Criteria.where("userId").is(userId).and("version").is(cartVersion)),
                new Update().set("items", List.of()).inc("version", 1).set("updatedAt", now), Cart.class).getMatchedCount());
        return new CheckoutResult(OrderDTO.from(order), false);
    }

    private CheckoutResult replay(Order existing, String userId, String key, String hash) {
        if (!Objects.equals(existing.getUserId(), userId) || !Objects.equals(existing.getIdempotencyKey(), key)
                || !Objects.equals(existing.getRequestHash(), hash)) throw conflict("Idempotency-Key đã được dùng cho payload khác");
        return new CheckoutResult(OrderDTO.from(existing), true);
    }

    private void validateCart(Cart cart, String userId, long expected) {
        if (cart == null || cart.getItems() == null || cart.getItems().isEmpty()) throw conflict("Giỏ hàng trống");
        if (!userId.equals(cart.getUserId()) || cart.getVersion() == null || cart.getVersion() != expected
                || cart.getItems().size() > CartService.MAX_ITEMS) throw conflict("Giỏ đã thay đổi hoặc không hợp lệ; hãy tải lại");
        Set<String> seen = new HashSet<>();
        for (CartItem item : cart.getItems())
            if (item == null || item.productId() == null || !item.productId().matches("\\S{1,100}")
                    || item.quantity() < 1 || item.quantity() > CartService.MAX_QUANTITY || !seen.add(item.productId()))
                throw conflict("Dữ liệu giỏ không hợp lệ");
    }

    public OrderDTO get(String actor, String id, boolean admin) {
        requireUser(actor);
        Order order = find(template, id);
        if (order == null || (!admin && !actor.equals(order.getUserId()))) throw missing();
        return OrderDTO.from(order);
    }

    public PageResponse<OrderDTO> list(String userId, boolean admin, OrderSearchRequest request) {
        requireUser(userId);
        var violations = validator.validate(request);
        if (!violations.isEmpty()) throw new ConstraintViolationException(violations);
        Criteria condition = Criteria.where("schemaVersion").is(1);
        if (!admin) condition.and("userId").is(userId);
        if (request.getStatus() != null) condition.and("status").is(request.getStatus());
        long count = template.count(Query.query(condition), Order.class);
        var page = request.pageable();
        List<OrderDTO> content = template.find(Query.query(condition).with(page), Order.class).stream().map(OrderDTO::from).toList();
        return PageResponse.from(new PageImpl<>(content, page, count));
    }

    public OrderDTO cancel(String actor, String id, boolean admin) { return changeStatus(actor, id, OrderStatus.CANCELLED, admin); }

    public OrderDTO changeStatus(String actor, String id, OrderStatus target, boolean admin) {
        requireUser(actor);
        if (target == null) throw new IllegalArgumentException("Thiếu trạng thái đơn");
        return transactions.execute(ops -> {
            Order order = find(ops, id);
            if (order == null || (!admin && !actor.equals(order.getUserId()))) throw missing();
            // Repeated cancellation is harmless, but customers cannot replay an ADMIN-only operation.
            if (target == OrderStatus.CANCELLED && order.getStatus() == OrderStatus.CANCELLED) return OrderDTO.from(order);
            if (!admin && (target != OrderStatus.CANCELLED || order.getStatus() != OrderStatus.PENDING))
                throw conflict("Khách chỉ được hủy đơn PENDING");
            if (admin && target == order.getStatus()) return OrderDTO.from(order);
            Payment payment = null;
            if ("VNPAY".equals(order.getPaymentMethod())) {
                if (target == OrderStatus.CANCELLED) {
                    // Cancelling a paid order would release stock while the customer stays charged.
                    if (order.getPaymentStatus() == PaymentStatus.PAID)
                        throw conflict("Đơn VNPay đã thanh toán nên không thể hủy. Cần hoàn tiền qua VNPay trước khi xử lý đơn.");
                    payment = ops.findOne(Query.query(
                            Criteria.where("orderId").is(order.getId()).and("schemaVersion").is(1)), Payment.class);
                    if (payment != null && (payment.getState() == OnlinePaymentState.SUCCEEDED
                            || payment.getState() == OnlinePaymentState.REFUND_REQUIRED))
                        throw conflict("Thanh toán VNPay đã ghi nhận tiền; cần đối soát trước khi hủy đơn.");
                    // ADMIN may cancel any unpaid order for manual handling (e.g. REQUIRES_RECONCILIATION).
                    // A customer may cancel only after the link expired plus the grace period for a late IPN.
                    if (!admin) requireCustomerCancellable(payment);
                } else if (order.getPaymentStatus() != PaymentStatus.PAID) {
                    throw conflict("Chua xac nhan thanh toan VNPay; khong duoc xu ly giao hang");
                }
            }

            boolean allowed = switch (order.getStatus()) {
                case PENDING -> target == OrderStatus.CONFIRMED || target == OrderStatus.CANCELLED;
                case CONFIRMED -> target == OrderStatus.SHIPPING || target == OrderStatus.CANCELLED;
                case SHIPPING -> target == OrderStatus.COMPLETED;
                default -> false;
            };
            if (!allowed || order.getVersion() == null) throw conflict("Chuyển trạng thái đơn không hợp lệ");
            Instant now = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
            // Acquire the order write before restoring resources; concurrent transitions cannot both restore.
            matched(ops.updateFirst(Query.query(Criteria.where("id").is(id).and("version").is(order.getVersion())
                    .and("status").is(order.getStatus()).and("schemaVersion").is(1)),
                    new Update().set("status", target).inc("version", 1).set("updatedAt", now)
                            .push("history", new OrderStatusEvent(target, actor, now))
                            .set("paymentStatus",
                                    "VNPAY".equals(order.getPaymentMethod()) && target == OrderStatus.CANCELLED ? PaymentStatus.CANCELLED
                                    : "VNPAY".equals(order.getPaymentMethod()) ? order.getPaymentStatus()
                                    : target == OrderStatus.COMPLETED ? PaymentStatus.PAID
                                    : target == OrderStatus.CANCELLED ? PaymentStatus.CANCELLED : PaymentStatus.UNPAID), Order.class).getMatchedCount());
            if (target == OrderStatus.CANCELLED) {
                restore(ops, order, now);
                // Close the payment in the same transaction. Otherwise it stays PENDING forever: the expiry job
                // skips cancelled orders and a later failure IPN cannot be acknowledged.
                // A success IPN that still arrives becomes REFUND_REQUIRED and never revives the order.
                if (payment != null && (payment.getState() == OnlinePaymentState.PENDING
                        || payment.getState() == OnlinePaymentState.REQUIRES_RECONCILIATION))
                    matched(ops.updateFirst(Query.query(Criteria.where("id").is(payment.getId())
                                    .and("version").is(payment.getVersion()).and("state").is(payment.getState())),
                            new Update().set("state", OnlinePaymentState.FAILED).set("updatedAt", now).inc("version", 1),
                            Payment.class).getMatchedCount());
            }
            Order saved = Objects.requireNonNull(find(ops, id));
            return OrderDTO.from(saved);
        });
    }

    private void restore(MongoOperations ops, Order order, Instant now) {
        for (OrderDetail item : order.getItems().stream().sorted(Comparator.comparing(OrderDetail::productId)).toList()) {
            matched(ops.updateFirst(Query.query(Criteria.where("id").is(item.productId())
                    .and("stockQuantity").gte(0).lte(Integer.MAX_VALUE - item.quantity()).and("version").gte(0)),
                    new Update().inc("stockQuantity", item.quantity()).inc("version", 1).set("updatedAt", utc(now)), Product.class).getMatchedCount());
            // Keep lifecycle/status/price unchanged, including INACTIVE or soft-deleted products.
        }
        if (order.getCoupon() != null) {
            matched(ops.updateFirst(Query.query(Criteria.where("id").is(order.getCoupon().couponId()).and("usedCount").gt(0)
                    .and("version").gte(0)), new Update().inc("usedCount", -1).inc("version", 1)
                    .set("updatedAt", utc(now)), Coupon.class).getMatchedCount());
        }
        // Cancellation does not restore the old cart: the user may already have a different cart.
    }

    // Signed provider failure or expired pending payment; release shares the payment transaction.
    void failOnline(MongoOperations ops, Order order, Instant now) {
        if (!"VNPAY".equals(order.getPaymentMethod()) || order.getStatus() != OrderStatus.PENDING
                || order.getPaymentStatus() != PaymentStatus.UNPAID || order.getVersion() == null)
            throw conflict("Đơn thanh toán không ở trạng thái có thể hoàn tài nguyên");
        matched(ops.updateFirst(Query.query(Criteria.where("id").is(order.getId()).and("version").is(order.getVersion())
                .and("status").is(OrderStatus.PENDING).and("paymentStatus").is(PaymentStatus.UNPAID)),
                new Update().set("status", OrderStatus.CANCELLED).set("paymentStatus", PaymentStatus.CANCELLED)
                        .inc("version", 1).set("updatedAt", now)
                        .push("history", new OrderStatusEvent(OrderStatus.CANCELLED, "system:vnpay", now)), Order.class).getMatchedCount());
        restore(ops, order, now);
    }

    private void requireCustomerCancellable(Payment payment) {
        if (payment == null || payment.getState() != OnlinePaymentState.PENDING || payment.getExpiresAt() == null)
            throw conflict("Đơn VNPay chỉ được hủy khi liên kết thanh toán đã hết hạn và chưa có kết quả thanh toán.");
        Instant now = clock.instant(), allowedAt = vnpay.releasableAt(payment.getExpiresAt());
        if (allowedAt.isAfter(now)) {
            long minutes = Math.max(1, (Duration.between(now, allowedAt).toSeconds() + 59) / 60);
            throw conflict("Hệ thống đang chờ VNPay xác nhận các giao dịch sát giờ hết hạn. Vui lòng thử hủy lại sau khoảng "
                    + minutes + " phút; đơn chưa thanh toán cũng sẽ được tự động hủy.");
        }
    }

    private Order find(MongoOperations ops, String id) {
        if (id == null || !id.matches("(?:cod|vnp)_[0-9a-f]{64}")) return null;
        return ops.findOne(Query.query(Criteria.where("id").is(id).and("schemaVersion").is(1)), Order.class);
    }
    private static void matched(long count) { if (count != 1) throw conflict("Dữ liệu đã thay đổi hoặc không thể hoàn tài nguyên; hãy tải lại"); }
    private static LocalDateTime utc(Instant now) { return LocalDateTime.ofInstant(now, ZoneOffset.UTC); }
    private static ResourceConflictException conflict(String message) { return new ResourceConflictException(message); }
    private static ResourceNotFoundException missing() { return new ResourceNotFoundException("Không tìm thấy đơn hàng"); }
    private static void requireUser(String user) { if (user == null || user.isBlank()) throw new BadCredentialsException("Không xác định được người dùng"); }
    private static String digest(String... parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String part : parts) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array()); digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
