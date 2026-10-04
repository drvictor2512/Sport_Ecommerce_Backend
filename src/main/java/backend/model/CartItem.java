package backend.model;

/** The cart is not an order snapshot: prices and display metadata come from the current catalog. */
public record CartItem(String productId, int quantity) {}
