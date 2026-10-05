package backend.service;

import backend.dto.cart.*;
import backend.exception.ResourceConflictException;
import backend.exception.ResourceNotFoundException;
import backend.model.*;
import backend.repository.CartRepository;
import backend.repository.ProductRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class CartService {
    public static final int MAX_ITEMS = 100;
    public static final int MAX_QUANTITY = 999;
    private static final int MAX_WRITE_ATTEMPTS = 3;
    private final CartRepository carts;
    private final ProductRepository products;
    private final Clock clock;

    public CartService(CartRepository carts, ProductRepository products, Clock clock) {
        this.carts = carts;
        this.products = products;
        this.clock = clock;
    }

    public CartDTO getCart(String userId) {
        return toDTO(load(userId));
    }

    public CartDTO addItem(String userId, AddCartItemRequest request) {
        if (request == null) throw new IllegalArgumentException("Thiếu thông tin sản phẩm");
        validateProductId(request.productId());
        validateQuantity(request.quantity());
        return mutate(userId, cart -> {
            List<CartItem> items = new ArrayList<>(cart.getItems());
            int index = indexOf(items, request.productId());
            int quantity = request.quantity() + (index < 0 ? 0 : items.get(index).quantity());
            if (quantity > MAX_QUANTITY) throw new ResourceConflictException("Mỗi sản phẩm trong giỏ tối đa 999 đơn vị");
            if (index < 0 && items.size() >= MAX_ITEMS) throw new ResourceConflictException("Giỏ tối đa 100 sản phẩm khác nhau");
            requirePurchasable(request.productId(), quantity);
            CartItem item = new CartItem(request.productId(), quantity);
            if (index < 0) items.add(item); else items.set(index, item);
            cart.setItems(items);
            return true;
        });
    }

    public CartDTO updateItem(String userId, String productId, UpdateCartItemRequest request) {
        validateProductId(productId);
        if (request == null) throw new IllegalArgumentException("Thiếu số lượng");
        validateQuantity(request.quantity());
        return mutate(userId, cart -> {
            List<CartItem> items = new ArrayList<>(cart.getItems());
            int index = indexOf(items, productId);
            if (index < 0) throw new ResourceNotFoundException("Sản phẩm không có trong giỏ");
            int oldQuantity = items.get(index).quantity();
            if (request.quantity() == oldQuantity) return false;
            // Customers may reduce/remove blocked items; only additions/increases require current stock.
            if (request.quantity() > oldQuantity) requirePurchasable(productId, request.quantity());
            items.set(index, new CartItem(productId, request.quantity()));
            cart.setItems(items);
            return true;
        });
    }

    public CartDTO removeItem(String userId, String productId) {
        validateProductId(productId);
        return mutate(userId, cart -> {
            List<CartItem> items = new ArrayList<>(cart.getItems());
            if (!items.removeIf(item -> item.productId().equals(productId))) return false;
            cart.setItems(items);
            return true;
        });
    }

    public CartDTO clearCart(String userId) {
        return mutate(userId, cart -> {
            if (cart.getItems().isEmpty()) return false;
            // Keep the empty document/version: deleting it would allow delete/recreate races.
            cart.setItems(new ArrayList<>());
            return true;
        });
    }

    private CartDTO mutate(String userId, Function<Cart, Boolean> change) {
        for (int attempt = 0; attempt < MAX_WRITE_ATTEMPTS; attempt++) {
            Cart cart = load(userId);
            boolean newCart = cart.getVersion() == null;
            if (!change.apply(cart)) return toDTO(cart);
            cart.setUpdatedAt(clock.instant());
            Cart saved;
            try {
                saved = carts.save(cart);
            } catch (OptimisticLockingFailureException e) {
                continue; // Definite failed CAS only; reread and recompute, never retry unknown network outcomes.
            } catch (DuplicateKeyException e) {
                if (!newCart) throw e;
                continue; // Two first requests tried to insert the same unique _id.
            }
            return toDTO(saved);
        }
        throw new ResourceConflictException("Giỏ vừa được cập nhật bởi yêu cầu khác. Vui lòng tải lại");
    }

    private Cart load(String userId) {
        if (userId == null || userId.isBlank()) throw new BadCredentialsException("Không xác định được người dùng");
        Optional<Cart> stored = carts.findById(userId);
        Cart cart = stored.orElseGet(() -> Cart.builder().userId(userId).createdAt(clock.instant()).build());
        // A null @Version is only legitimate for a new, unsaved cart. Never treat persisted data as a new insert.
        if (stored.isPresent() && cart.getVersion() == null) throw invalidCart();
        validateStoredCart(cart, userId);
        return cart;
    }

    private void validateStoredCart(Cart cart, String userId) {
        if (!userId.equals(cart.getUserId()) || cart.getItems() == null || cart.getItems().size() > MAX_ITEMS
                || (cart.getVersion() != null && cart.getVersion() < 0)) throw invalidCart();
        Set<String> seen = new HashSet<>();
        for (CartItem item : cart.getItems()) {
            if (item == null || !validProductId(item.productId()) || item.quantity() < 1
                    || item.quantity() > MAX_QUANTITY || !seen.add(item.productId())) throw invalidCart();
        }
    }

    private ResourceConflictException invalidCart() {
        return new ResourceConflictException("Dữ liệu giỏ không hợp lệ; cần kiểm tra trước khi cập nhật");
    }

    private void requirePurchasable(String productId, int quantity) {
        Product product = products.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm đang bán"));
        // @Id may accept ObjectId aliases (e.g. uppercase hex); store only the catalog's canonical ID.
        if (!visible(product) || !productId.equals(product.getId()))
            throw new ResourceNotFoundException("Không tìm thấy sản phẩm đang bán");
        if (product.getPrice() == null || product.getPrice().signum() <= 0)
            throw new ResourceConflictException("Giá sản phẩm chưa hợp lệ");
        if (product.getStatus() != ProductStatus.ACTIVE || product.getStockQuantity() < quantity)
            throw new ResourceConflictException("Sản phẩm hết hàng hoặc không đủ tồn kho cho số lượng trong giỏ");
    }

    private CartDTO toDTO(Cart cart) {
        if (cart.getItems().isEmpty()) return new CartDTO(List.of(), 0, 0, BigDecimal.ZERO, false, cart.getVersion());
        List<String> ids = cart.getItems().stream().map(CartItem::productId).toList();
        Map<String, Product> catalog = products.findAllById(ids).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        List<CartItemDTO> items = cart.getItems().stream().map(item -> itemDTO(item, catalog.get(item.productId()))).toList();
        boolean pricesComplete = items.stream().allMatch(item -> item.subtotal() != null);
        BigDecimal total = pricesComplete ? items.stream().map(CartItemDTO::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add) : null;
        boolean ready = items.stream().allMatch(item -> item.availability() == CartItemAvailability.AVAILABLE);
        return new CartDTO(items, items.size(), items.stream().mapToInt(CartItemDTO::quantity).sum(), total, ready, cart.getVersion());
    }

    private CartItemDTO itemDTO(CartItem item, Product product) {
        // Do not expose hidden/deleted catalog metadata through a historical cart reference.
        if (!visible(product) || product.getPrice() == null || product.getPrice().signum() <= 0) {
            return new CartItemDTO(item.productId(), item.quantity(), null, null, null, null, null,
                    CartItemAvailability.UNAVAILABLE, "Sản phẩm không còn khả dụng; hãy xóa khỏi giỏ");
        }
        CartItemAvailability availability = product.getStatus() == ProductStatus.OUT_OF_STOCK || product.getStockQuantity() <= 0
                ? CartItemAvailability.OUT_OF_STOCK
                : product.getStockQuantity() < item.quantity() ? CartItemAvailability.INSUFFICIENT_STOCK : CartItemAvailability.AVAILABLE;
        String message = switch (availability) {
            case AVAILABLE -> null;
            case OUT_OF_STOCK -> "Sản phẩm đang hết hàng";
            case INSUFFICIENT_STOCK -> "Số lượng trong giỏ vượt tồn kho hiện tại";
            case UNAVAILABLE -> throw new IllegalStateException("Unexpected availability");
        };
        String image = product.getImageUrls() == null || product.getImageUrls().isEmpty() ? null : product.getImageUrls().getFirst();
        return new CartItemDTO(item.productId(), item.quantity(), product.getName(), image, product.getPrice(),
                product.getPrice().multiply(BigDecimal.valueOf(item.quantity())), product.getStockQuantity(), availability, message);
    }

    private boolean visible(Product product) {
        return product != null && product.getDeletedAt() == null
                && (product.getStatus() == ProductStatus.ACTIVE || product.getStatus() == ProductStatus.OUT_OF_STOCK);
    }

    private int indexOf(List<CartItem> items, String id) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).productId().equals(id)) return i;
        return -1;
    }

    private boolean validProductId(String id) { return id != null && id.matches("\\S{1,100}"); }
    private void validateProductId(String id) {
        if (!validProductId(id)) throw new IllegalArgumentException("productId phải từ 1–100 ký tự, không chứa khoảng trắng");
    }
    private void validateQuantity(Integer quantity) {
        if (quantity == null || quantity < 1 || quantity > MAX_QUANTITY)
            throw new IllegalArgumentException("quantity phải từ 1 đến 999");
    }
}
