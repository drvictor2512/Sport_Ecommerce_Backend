package backend.service;

import backend.dto.order.CheckoutRequest;
import backend.dto.payment.*;
import backend.exception.*;
import backend.model.*;
import org.springframework.dao.*;
import org.springframework.data.mongodb.core.*;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.util.MultiValueMap;
import java.math.BigInteger;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class PaymentService {
    public record CheckoutResult(VnpayCheckoutDTO checkout, boolean replayed) {}
    private final MongoTemplate mongo;
    private final OrderTransactions transactions;
    private final OrderService orders;
    private final VnpayGateway gateway;
    private final Clock clock;
    public PaymentService(MongoTemplate mongo, OrderTransactions transactions, OrderService orders, VnpayGateway gateway, Clock clock) {
        this.mongo = mongo; this.transactions = transactions; this.orders = orders; this.gateway = gateway; this.clock = clock;
    }
    public CheckoutResult checkout(String actor, String key, CheckoutRequest request, String clientIp) {
        requireActor(actor); gateway.requireReady(); VnpayGateway.requireIp(clientIp);
        // Retry only duplicate _id races; a transient/unknown commit is handled by OrderTransactions.
        try { return transactions.execute(ops -> checkout(ops, actor, key, request, clientIp)); }
        catch (DuplicateKeyException e) { return transactions.execute(ops -> checkout(ops, actor, key, request, clientIp)); }
    }
    private CheckoutResult checkout(MongoOperations ops, String actor, String key, CheckoutRequest request, String clientIp) {
        var result = orders.checkoutOnline(ops, actor, key, request, (session, order) -> {
            Payment payment = Payment.builder().id(paymentId(order.getId())).schemaVersion(1).orderId(order.getId())
                    .userId(actor).merchant(gateway.merchant()).currency("VND").amount(order.getGrandTotal())
                    .state(OnlinePaymentState.PENDING).createdAt(order.getCreatedAt()).updatedAt(order.getCreatedAt())
                    .expiresAt(gateway.expiresAt(order.getCreatedAt())).build();
            payment.setPaymentUrl(gateway.paymentUrl(payment, clientIp)); // Local signing only, no network inside TX.
            session.insert(payment);
        });
        Payment payment = load(ops, paymentId(result.order().id()));
        if (payment == null) throw new ResourceConflictException("Đơn VNPay thiếu Payment; cần kiểm tra dữ liệu");
        return new CheckoutResult(new VnpayCheckoutDTO(result.order(), PaymentDTO.from(payment, now())), result.replayed());
    }
    public PaymentDTO get(String actor, String id, boolean admin) {
        requireActor(actor);
        Payment p = load(mongo, id);
        if (p == null || (!admin && !actor.equals(p.getUserId()))) throw new ResourceNotFoundException("Không tìm thấy thanh toán");
        return PaymentDTO.from(p, now());
    }

    // The payment and order writes share a transaction with stock/coupon restoration.
    // The version/state predicates serialize this worker with a concurrent VNPay IPN.
    public boolean expirePending(String id) {
        return transactions.execute(ops -> {
            Payment payment = load(ops, id);
            Instant at = now();
            // The grace period lets a last-second payment's IPN arrive before stock/coupon are released.
            if (payment == null || payment.getState() != OnlinePaymentState.PENDING || payment.getVersion() == null
                    || payment.getExpiresAt() == null || gateway.releasableAt(payment.getExpiresAt()).isAfter(at)) return false;
            Order order = ops.findOne(Query.query(Criteria.where("id").is(payment.getOrderId())
                    .and("schemaVersion").is(1)), Order.class);
            if (order == null || !"VNPAY".equals(order.getPaymentMethod())
                    || !Objects.equals(payment.getUserId(), order.getUserId())) return false;
            if (order.getStatus() == OrderStatus.CANCELLED) {
                // Every cancellation already released stock/coupon. Older code cancelled orders without closing
                // their payment; close it only, otherwise it stays PENDING and blocks this job's oldest-first scan.
                closeExpired(ops, payment, at);
                return true;
            }
            if (order.getStatus() != OrderStatus.PENDING || order.getPaymentStatus() != PaymentStatus.UNPAID
                    || !"VND".equals(payment.getCurrency()) || !"VND".equals(order.getCurrency())
                    || order.getGrandTotal() == null || payment.getAmount() == null
                    || order.getGrandTotal().compareTo(payment.getAmount()) != 0) return false;
            closeExpired(ops, payment, at);
            orders.failOnline(ops, order, at);
            return true;
        });
    }

    private void closeExpired(MongoOperations ops, Payment payment, Instant at) {
        matched(ops.updateFirst(Query.query(Criteria.where("id").is(payment.getId()).and("version").is(payment.getVersion())
                        .and("state").is(OnlinePaymentState.PENDING).and("expiresAt").lte(gateway.releaseCutoff(at))),
                new Update().set("state", OnlinePaymentState.FAILED).set("updatedAt", at).inc("version", 1),
                Payment.class).getMatchedCount());
    }

    public VnpayReturnDTO browserReturn(MultiValueMap<String, String> params) {
        Map<String, String> fields = gateway.verifiedCallback(params);
        return new VnpayReturnDTO(fields.get("vnp_TxnRef"), fields.get("vnp_ResponseCode"), fields.get("vnp_TransactionStatus"),
                "Đây là kết quả trình duyệt, không xác nhận đơn đã trả tiền. Đăng nhập và GET payment để xem trạng thái server.");
    }
    public VnpayIpnResponse ipn(MultiValueMap<String, String> params) {
        Map<String, String> fields;
        try { fields = gateway.verifiedCallback(params); }
        catch (IllegalArgumentException e) { return reply("97", "Invalid signature or parameters"); }
        catch (PaymentGatewayException e) { return reply("99", "Payment gateway unavailable"); }
        try { return transactions.execute(ops -> apply(ops, fields)); }
        catch (RuntimeException e) {
            return reply("99", "Unable to confirm; retry later"); // Retry on uncertain commit; never report 00 before commit.
        }
    }
    private VnpayIpnResponse apply(MongoOperations ops, Map<String, String> fields) {
        Payment p = load(ops, fields.get("vnp_TxnRef"));
        if (p == null || !gateway.merchant().equals(p.getMerchant()) || !"VND".equals(p.getCurrency())) return reply("01", "Payment not found");
        if (!new BigInteger(fields.get("vnp_Amount")).equals(new BigInteger(VnpayGateway.providerAmount(p.getAmount()))))
            return reply("04", "Invalid amount");
        String status = fields.get("vnp_TransactionStatus"), response = fields.get("vnp_ResponseCode");
        boolean success = "00".equals(status) && "00".equals(response);
        // Only documented terminal error 02 with known unpaid failures can release resources.
        // 01 incomplete, 04 reversal, 07 suspected fraud, refund/unknown states require reconciliation.
        boolean failed = "02".equals(status) && Set.of("09", "10", "11", "12", "13", "24", "51", "65", "75", "79").contains(response);
        if (p.getState() == OnlinePaymentState.SUCCEEDED || p.getState() == OnlinePaymentState.REFUND_REQUIRED) {
            if (success && !Objects.equals(p.getTransactionNo(), fields.get("vnp_TransactionNo")))
                return reply("99", "Conflicting transaction; reconciliation required");
            return reply("02", "Payment already confirmed"); // Never downgrade paid on out-of-order failure.
        }
        if (p.getState() == OnlinePaymentState.FAILED && !success) return reply("02", "Payment already confirmed");
        if (!success && !failed && p.getState() == OnlinePaymentState.REQUIRES_RECONCILIATION
                && Objects.equals(p.getResponseCode(), response) && Objects.equals(p.getTransactionStatus(), status))
            return reply("02", "Result already recorded; reconciliation required");
        Order order = ops.findOne(Query.query(Criteria.where("id").is(p.getOrderId()).and("schemaVersion").is(1)), Order.class);
        if (order == null || !"VNPAY".equals(order.getPaymentMethod()) || !Objects.equals(p.getUserId(), order.getUserId())
                || !"VND".equals(order.getCurrency()) || order.getGrandTotal() == null || order.getGrandTotal().compareTo(p.getAmount()) != 0)
            throw new ResourceConflictException("Payment/order snapshot không khớp");
        Instant now = now();
        Update update = new Update().inc("version", 1).set("updatedAt", now).set("responseCode", response).set("transactionStatus", status);
        if (success) {
            String txn = fields.get("vnp_TransactionNo");
            if (txn == null || !txn.matches("[0-9]{1,15}") || new BigInteger(txn).signum() <= 0)
                throw new IllegalArgumentException("Thiếu mã giao dịch thành công");
            Instant paidAt = VnpayGateway.paidAt(fields.get("vnp_PayDate"));
            if (paidAt.isBefore(p.getCreatedAt().truncatedTo(ChronoUnit.SECONDS)) || paidAt.isAfter(now.plusSeconds(300)))
                throw new IllegalArgumentException("Ngày thanh toán ngoài khoảng hợp lệ");
            String ledgerId = "VNPAY:" + p.getMerchant() + ":" + new BigInteger(txn); // Normalize numeric aliases.
            ProviderTransaction existing = ops.findById(ledgerId, ProviderTransaction.class);
            if (existing != null && !existing.paymentId().equals(p.getId()))
                throw new ResourceConflictException("Giao dịch provider đã gắn Payment khác");
            if (existing == null) ops.insert(new ProviderTransaction(ledgerId, p.getId(), now));
            if (p.getState() == OnlinePaymentState.FAILED || order.getStatus() == OrderStatus.CANCELLED) {
                // Paid after resources were released: NEVER resurrect/re-reserve the cancelled order.
                update.set("state", OnlinePaymentState.REFUND_REQUIRED);
            } else {
                if (order.getStatus() != OrderStatus.PENDING || order.getPaymentStatus() != PaymentStatus.UNPAID || order.getVersion() == null)
                    throw new ResourceConflictException("Đơn không ở trạng thái chờ thanh toán");
                matched(ops.updateFirst(Query.query(Criteria.where("id").is(order.getId()).and("version").is(order.getVersion())
                        .and("status").is(OrderStatus.PENDING).and("paymentStatus").is(PaymentStatus.UNPAID)),
                        new Update().set("paymentStatus", PaymentStatus.PAID).inc("version", 1).set("updatedAt", now), Order.class).getMatchedCount());
                update.set("state", OnlinePaymentState.SUCCEEDED);
            }
            update.set("transactionNo", txn).set("paidAt", paidAt);
        } else if (failed) {
            orders.failOnline(ops, order, now);
            update.set("state", OnlinePaymentState.FAILED);
        } else {
            update.set("state", OnlinePaymentState.REQUIRES_RECONCILIATION); // Keep stock/coupon reservation.
        }
        matched(ops.updateFirst(Query.query(Criteria.where("id").is(p.getId()).and("version").is(p.getVersion())
                .and("state").is(p.getState())), update, Payment.class).getMatchedCount());
        return reply("00", "Confirm Success");
    }
    private static Payment load(MongoOperations ops, String id) {
        if (id == null || !id.matches("VP[0-9a-f]{64}")) return null;
        return ops.findOne(Query.query(Criteria.where("id").is(id).and("schemaVersion").is(1)), Payment.class);
    }
    public static String paymentId(String orderId) { return "VP" + orderId.substring(4); }
    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MILLIS); }
    private static VnpayIpnResponse reply(String code, String message) { return new VnpayIpnResponse(code, message); }
    private static void matched(long count) { if (count != 1) throw new ResourceConflictException("Payment đã thay đổi; thử lại"); }
    private static void requireActor(String actor) { if (actor == null || actor.isBlank()) throw new BadCredentialsException("Thiếu người dùng"); }
}
