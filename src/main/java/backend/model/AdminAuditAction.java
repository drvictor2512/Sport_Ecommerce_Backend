package backend.model;

/** Explicit allowlist: never accept action/resource type from a write request. */
public enum AdminAuditAction {
    PAYMENT_RECONCILED,
    ACCOUNT_ACCESS_CHANGED, PRODUCT_CREATED, PRODUCT_UPDATED, PRODUCT_DELETED, PRODUCT_RESTORED,
    COUPON_CREATED, COUPON_UPDATED, COUPON_DELETED, ORDER_STATUS_CHANGED, REVIEW_HIDDEN, REVIEW_UNHIDDEN
}
