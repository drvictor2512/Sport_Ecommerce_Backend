package backend.service;

import backend.exception.ResourceConflictException;
import backend.model.Category;
import backend.model.Product;
import backend.model.SubCategory;
import backend.model.AdminAuditAction;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/** All API/seed writes that introduce a product reference participate in the same Category write fence. */
@Service
public class CatalogReferenceWrites {
    private final OrderTransactions transactions;
    private final AdminAuditService audit;

    // The existing runner is domain-independent: one session, snapshot/primary/majority and labelled retry.
    public CatalogReferenceWrites(OrderTransactions transactions, AdminAuditService audit) {
        this.transactions = transactions; this.audit = audit;
    }

    public Product saveProduct(Product candidate, boolean restoring, String actor) {
        AdminAuditService.requireActor(actor);
        boolean creating = candidate.getId() == null;
        if (creating) candidate.setId(UUID.randomUUID().toString()); // Stable across driver callback retries.
        if (!creating && (candidate.getVersion() == null || candidate.getVersion() < 0)) throw invalidVersion();
        return transactions.execute(ops -> {
            // Mongo save/insert mutate version/auditing fields. Never reuse an aborted attempt's entity.
            Product product = new Product();
            BeanUtils.copyProperties(candidate, product);
            Product current = null;
            if (!creating) {
                current = ops.findById(product.getId(), Product.class);
                if (current == null || !java.util.Objects.equals(current.getVersion(), candidate.getVersion())) throw stale();
            }
            List<Category> parents = ops.find(Query.query(Criteria.where("subCategories.id").is(product.getSubCategoryId())).limit(2), Category.class);
            if (parents.isEmpty()) {
                if (restoring) throw new ResourceConflictException("Danh mục con của sản phẩm không còn tồn tại; cần xử lý dữ liệu trước khi khôi phục");
                throw new IllegalArgumentException("Danh mục con không tồn tại");
            }
            if (parents.size() != 1) throw new ResourceConflictException("ID danh mục con trùng giữa các danh mục; cần đối soát dữ liệu");
            Category parent = parents.getFirst();
            if (parent.getVersion() == null || parent.getVersion() < 0) throw invalidVersion();
            // A read-only check would allow write skew. Increment is a real write, not a no-op $set.
            if (ops.updateFirst(Query.query(Criteria.where("id").is(parent.getId()).and("version").is(parent.getVersion())),
                    new Update().inc("version", 1), Category.class).getMatchedCount() != 1) throw stale();
            Product saved = creating ? ops.insert(product) : ops.save(product);
            audit.append(ops, actor, creating ? AdminAuditAction.PRODUCT_CREATED
                            : restoring ? AdminAuditAction.PRODUCT_RESTORED : AdminAuditAction.PRODUCT_UPDATED,
                    saved.getId(), AdminAuditService.snapshot(current), AdminAuditService.snapshot(saved), null);
            return saved;
        });
    }

    public Category saveCategoryRemovingChildren(Category candidate, List<String> removedIds) {
        if (candidate.getVersion() == null || candidate.getVersion() < 0) throw invalidVersion();
        return transactions.execute(ops -> {
            Category copy = new Category();
            BeanUtils.copyProperties(candidate, copy);
            Category saved = ops.save(copy); // Versioned write obtains the same fence before reading Product.
            ensureNoProducts(ops, removedIds, "Không thể bỏ danh mục con đang có sản phẩm");
            return saved;
        });
    }

    public void deleteCategory(Category candidate) {
        if (candidate.getVersion() == null || candidate.getVersion() < 0) throw invalidVersion();
        List<String> ids = candidate.getSubCategories() == null ? List.of()
                : candidate.getSubCategories().stream().map(SubCategory::getId).toList();
        transactions.execute(ops -> {
            if (ops.remove(Query.query(Criteria.where("id").is(candidate.getId()).and("version").is(candidate.getVersion())),
                    Category.class).getDeletedCount() != 1) throw stale();
            ensureNoProducts(ops, ids, "Không thể xóa danh mục đang có sản phẩm");
            return null;
        });
    }

    private void ensureNoProducts(MongoOperations ops, List<String> ids, String message) {
        if (!ids.isEmpty() && ops.exists(Query.query(Criteria.where("subCategoryId").in(ids)), Product.class))
            throw new IllegalArgumentException(message + ", kể cả sản phẩm đã xóa mềm. Cần khôi phục và chuyển sản phẩm sang danh mục khác trước");
    }
    private ResourceConflictException invalidVersion() { return new ResourceConflictException("Version catalog không hợp lệ; cần đối soát dữ liệu"); }
    private OptimisticLockingFailureException stale() { return new OptimisticLockingFailureException("Catalog changed; reload before writing"); }
}
