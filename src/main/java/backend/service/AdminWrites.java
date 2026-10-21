package backend.service;

import backend.util.ActorValidation;
import backend.exception.ResourceConflictException;
import backend.model.*;
import backend.repository.UserStateRepositoryImpl;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/** Versioned admin writes. No provider calls in retryable transaction callbacks. */
@Service
public class AdminWrites {
    private final OrderTransactions transactions;
    private final Clock clock;
    public AdminWrites(OrderTransactions transactions, Clock clock) {
        this.transactions = transactions; this.clock = clock;
    }
    public Coupon saveCoupon(Coupon candidate, String actor, boolean creating) {
        ActorValidation.requireActor(actor);
        if (creating) candidate.setId(UUID.randomUUID().toString());
        else requireVersion(candidate.getVersion());
        return transactions.execute(ops -> {
            Coupon before = creating ? null : ops.findById(candidate.getId(), Coupon.class);
            if (!creating && (before == null || !Objects.equals(before.getVersion(), candidate.getVersion()))) throw stale();
            Coupon copy = new Coupon(); BeanUtils.copyProperties(candidate, copy);
            Coupon saved = creating ? ops.insert(copy) : ops.save(copy);

            return saved;
        });
    }
    public void deleteCoupon(Coupon expected, String actor) {
        ActorValidation.requireActor(actor); requireVersion(expected.getVersion());
        transactions.execute(ops -> {
            Coupon current = ops.findById(expected.getId(), Coupon.class);
            if (current == null || !Objects.equals(current.getVersion(), expected.getVersion())) throw stale();
            if (current.getUsedCount() > 0 || current.isHasBeenUsed()) throw new ResourceConflictException("Coupon đã có lịch sử sử dụng; hãy ngừng áp dụng thay vì xóa");
            if (ops.remove(Query.query(Criteria.where("id").is(current.getId()).and("version").is(current.getVersion())
                    .and("usedCount").is(0).and("hasBeenUsed").ne(true)), Coupon.class).getDeletedCount() != 1) throw stale();

            return null;
        });
    }
    public void deleteProduct(Product candidate, String actor) {
        ActorValidation.requireActor(actor); requireVersion(candidate.getVersion());
        transactions.execute(ops -> {
            Product before = ops.findById(candidate.getId(), Product.class);
            if (before == null || !Objects.equals(before.getVersion(), candidate.getVersion())) throw stale();
            Product copy = new Product(); BeanUtils.copyProperties(candidate, copy);
            ops.save(copy);

            return null;
        });
    }
    public User updateAccess(User expected, UserEnum role, boolean locked, String actor) {
        ActorValidation.requireActor(actor);
        return transactions.execute(ops -> {
            User changed = UserStateRepositoryImpl.updateAccess(ops, expected, role, locked, LocalDateTime.now(clock));
            if (changed == null) throw new ResourceConflictException("Tài khoản đã thay đổi. Vui lòng tải lại");

            return changed;
        });
    }
    private void requireVersion(Long version) {
        if (version == null || version < 0) throw new ResourceConflictException("Version không hợp lệ; cần đối soát dữ liệu");
    }
    private OptimisticLockingFailureException stale() { return new OptimisticLockingFailureException("Resource changed; reload before writing"); }
}
