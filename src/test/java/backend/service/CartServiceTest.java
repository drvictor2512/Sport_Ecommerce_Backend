package backend.service;

import backend.dto.cart.*;
import backend.exception.ResourceConflictException;
import backend.exception.ResourceNotFoundException;
import backend.model.*;
import backend.repository.CartRepository;
import backend.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.dao.*;
import org.springframework.security.authentication.BadCredentialsException;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CartServiceTest {
    private static final Instant NOW = Instant.parse("2026-10-04T00:00:00Z");
    @Mock CartRepository carts;
    @Mock ProductRepository products;
    CartService service;
    Product product;

    @BeforeEach
    void setup() {
        service = new CartService(carts, products, Clock.fixed(NOW, ZoneOffset.UTC));
        product = Product.builder().id("p1").name("Bóng đá").price(new BigDecimal("0.1"))
                .stockQuantity(999).status(ProductStatus.ACTIVE).imageUrls(List.of("https://example.com/image.png")).build();
    }

    @Test
    void emptyGetDoesNotCreateDocumentOrReadCatalog() {
        var dto = service.getCart("u1");
        assertThat(dto.items()).isEmpty();
        assertThat(dto.itemsTotal()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(dto.checkoutReady()).isFalse();
        verify(carts, never()).save(any());
        verifyNoInteractions(products);
    }

    @Test
    void firstAddCreatesOnlyIdsQuantitiesAndOwnerFromArgument() {
        writableProduct();
        var dto = service.addItem("u1", new AddCartItemRequest("p1", 3));
        assertThat(dto.items()).singleElement().satisfies(item -> {
            assertThat(item.unitPrice()).isEqualByComparingTo("0.1");
            assertThat(item.subtotal()).isEqualByComparingTo("0.3");
            assertThat(item.imageUrl()).isEqualTo("https://example.com/image.png");
        });
        assertThat(dto.totalQuantity()).isEqualTo(3);
        assertThat(dto.itemsTotal()).isEqualByComparingTo("0.3");
        assertThat(dto.checkoutReady()).isTrue();
        verify(carts).save(argThat(cart -> cart.getUserId().equals("u1") && cart.getItems().equals(List.of(new CartItem("p1", 3)))
                && cart.getCreatedAt().equals(NOW) && cart.getUpdatedAt().equals(NOW)));
        verify(products, never()).save(any());
    }

    @Test
    void addsMergeOneItemAndPutSetsAbsoluteQuantity() {
        when(carts.findById("u1")).thenReturn(Optional.of(cart(4)));
        writableProduct();
        assertThat(service.addItem("u1", new AddCartItemRequest("p1", 2)).totalQuantity()).isEqualTo(6);
        assertThat(service.updateItem("u1", "p1", new UpdateCartItemRequest(3)).totalQuantity()).isEqualTo(3);
    }

    @Test
    void putSameQuantityDoesNotSaveOrValidateStock() {
        when(carts.findById("u1")).thenReturn(Optional.of(cart(4)));
        product.setStatus(ProductStatus.OUT_OF_STOCK);
        when(products.findAllById(any())).thenReturn(List.of(product));
        assertThat(service.updateItem("u1", "p1", new UpdateCartItemRequest(4)).checkoutReady()).isFalse();
        verify(carts, never()).save(any());
        verify(products, never()).findById(anyString());
    }

    @Test
    void missingPutIs404AndNeverCreatesCart() {
        assertThatThrownBy(() -> service.updateItem("u1", "p1", new UpdateCartItemRequest(2)))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(carts, never()).save(any());
        verifyNoInteractions(products);
    }

    @Test
    void removeAndClearAreIdempotentAndNeverDeleteCartDocument() {
        when(carts.findById("u1")).thenReturn(Optional.of(cart(4)));
        when(carts.save(any())).thenAnswer(call -> call.getArgument(0));
        assertThat(service.removeItem("u1", "p1").items()).isEmpty();
        assertThat(service.removeItem("u1", "p1").items()).isEmpty();
        assertThat(service.clearCart("u1").items()).isEmpty();
        verify(carts, times(1)).save(any());
        verify(carts, never()).delete(any());
        verifyNoInteractions(products);
    }

    @Test
    void absentRemoveAndClearDoNotCreateDocuments() {
        service.removeItem("u1", "p1");
        service.clearCart("u1");
        verify(carts, never()).save(any());
        verifyNoInteractions(products);
    }

    @Test
    void clearPreservesVersionAndCreationTimestamp() {
        Cart cart = cart(4);
        cart.setCreatedAt(NOW.minusSeconds(100));
        when(carts.findById("u1")).thenReturn(Optional.of(cart));
        when(carts.save(any())).thenAnswer(call -> call.getArgument(0));
        service.clearCart("u1");
        verify(carts).save(argThat(saved -> saved.getItems().isEmpty() && saved.getVersion() == 1L
                && saved.getCreatedAt().equals(NOW.minusSeconds(100))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"inactive", "deleted", "missing", "nullStatus", "idAlias"})
    void addHiddenAndMissingProductsIs404(String kind) {
        if (!kind.equals("missing")) {
            if (kind.equals("inactive")) product.setStatus(ProductStatus.INACTIVE);
            if (kind.equals("deleted")) product.setDeletedAt(LocalDateTime.now());
            if (kind.equals("nullStatus")) product.setStatus(null);
            if (kind.equals("idAlias")) product.setId("different-canonical-id");
            when(products.findById("p1")).thenReturn(Optional.of(product));
        }
        assertThatThrownBy(() -> service.addItem("u1", new AddCartItemRequest("p1", 1)))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(carts, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"outOfStockStatus", "zeroStock", "lowStock", "nullPrice", "zeroPrice", "negativePrice"})
    void addRejectsUnpurchasableCurrentCatalog(String kind) {
        if (kind.equals("outOfStockStatus")) product.setStatus(ProductStatus.OUT_OF_STOCK);
        if (kind.equals("zeroStock")) product.setStockQuantity(0);
        if (kind.equals("lowStock")) product.setStockQuantity(1);
        if (kind.equals("nullPrice")) product.setPrice(null);
        if (kind.equals("zeroPrice")) product.setPrice(BigDecimal.ZERO);
        if (kind.equals("negativePrice")) product.setPrice(BigDecimal.ONE.negate());
        when(products.findById("p1")).thenReturn(Optional.of(product));
        assertThatThrownBy(() -> service.addItem("u1", new AddCartItemRequest("p1", 2)))
                .isInstanceOf(ResourceConflictException.class);
        verify(carts, never()).save(any());
    }

    @Test
    void stockCheckUsesFinalMergedQuantity() {
        when(carts.findById("u1")).thenReturn(Optional.of(cart(4)));
        product.setStockQuantity(5);
        when(products.findById("p1")).thenReturn(Optional.of(product));
        assertThatThrownBy(() -> service.addItem("u1", new AddCartItemRequest("p1", 2))).isInstanceOf(ResourceConflictException.class);
        verify(carts, never()).save(any());
    }

    @Test
    void sumQuantityCannotOverflowPolicy() {
        when(carts.findById("u1")).thenReturn(Optional.of(cart(999)));
        assertThatThrownBy(() -> service.addItem("u1", new AddCartItemRequest("p1", 1))).isInstanceOf(ResourceConflictException.class);
        verifyNoInteractions(products);
    }

    @Test
    void fullCartRejectsNewProductButCanIncreaseExisting() {
        Cart cart = cart(1);
        cart.setItems(IntStream.rangeClosed(1, 100).mapToObj(i -> new CartItem("p" + i, 1)).toList());
        when(carts.findById("u1")).thenReturn(Optional.of(cart));
        assertThatThrownBy(() -> service.addItem("u1", new AddCartItemRequest("new", 1))).isInstanceOf(ResourceConflictException.class);
        writableProduct();
        assertThat(service.addItem("u1", new AddCartItemRequest("p1", 1)).distinctItems()).isEqualTo(100);
    }

    @ParameterizedTest
    @ValueSource(strings = {"inactive", "deleted", "missing", "nullPrice"})
    void readRetainsBlockedReferencesWithoutLeakingHiddenMetadata(String kind) {
        when(carts.findById("u1")).thenReturn(Optional.of(cart(4)));
        if (kind.equals("inactive")) product.setStatus(ProductStatus.INACTIVE);
        if (kind.equals("deleted")) product.setDeletedAt(LocalDateTime.now());
        if (kind.equals("nullPrice")) product.setPrice(null);
        when(products.findAllById(any())).thenReturn(kind.equals("missing") ? List.of() : List.of(product));
        var dto = service.getCart("u1");
        assertThat(dto.items()).singleElement().satisfies(item -> {
            assertThat(item.productId()).isEqualTo("p1");
            assertThat(item.quantity()).isEqualTo(4);
            assertThat(item.availability()).isEqualTo(CartItemAvailability.UNAVAILABLE);
            assertThat(item.productName()).isNull();
            assertThat(item.unitPrice()).isNull();
            assertThat(item.imageUrl()).isNull();
            assertThat(item.stockQuantity()).isNull();
        });
        assertThat(dto.itemsTotal()).isNull();
        assertThat(dto.checkoutReady()).isFalse();
        verify(carts, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2, 10})
    void viewUsesCurrentStockAndPriceWithoutDroppingItems(int stock) {
        when(carts.findById("u1")).thenReturn(Optional.of(cart(4)));
        product.setStockQuantity(stock);
        product.setPrice(new BigDecimal("1.2345"));
        when(products.findAllById(any())).thenReturn(List.of(product));
        var dto = service.getCart("u1");
        assertThat(dto.itemsTotal()).isEqualByComparingTo("4.9380");
        assertThat(dto.items().getFirst().availability()).isEqualTo(stock == 0 ? CartItemAvailability.OUT_OF_STOCK
                : stock < 4 ? CartItemAvailability.INSUFFICIENT_STOCK : CartItemAvailability.AVAILABLE);
        assertThat(dto.checkoutReady()).isEqualTo(stock >= 4);
    }

    @Test
    void reduceAndRemoveUnavailableItemDoNotRequireProductToExist() {
        when(carts.findById("u1")).thenReturn(Optional.of(cart(4)));
        when(carts.save(any())).thenAnswer(call -> call.getArgument(0));
        assertThat(service.updateItem("u1", "p1", new UpdateCartItemRequest(2)).totalQuantity()).isEqualTo(2);
        assertThat(service.removeItem("u1", "p1").items()).isEmpty();
        verify(products, never()).findById(anyString());
    }

    @Test
    void optimisticConflictRereadsAndRecomputesIncrement() {
        when(carts.findById("u1")).thenReturn(Optional.of(cart(4)), Optional.of(cart(6)));
        when(products.findById("p1")).thenReturn(Optional.of(product));
        when(products.findAllById(any())).thenReturn(List.of(product));
        when(carts.save(any())).thenThrow(new OptimisticLockingFailureException("race")).thenAnswer(call -> call.getArgument(0));
        assertThat(service.addItem("u1", new AddCartItemRequest("p1", 2)).totalQuantity()).isEqualTo(8);
        verify(carts, times(2)).findById("u1");
    }

    @Test
    void firstInsertCollisionRetriesExistingCart() {
        when(carts.findById("u1")).thenReturn(Optional.empty(), Optional.of(cart(2)));
        when(products.findById("p1")).thenReturn(Optional.of(product));
        when(products.findAllById(any())).thenReturn(List.of(product));
        when(carts.save(any())).thenThrow(new DuplicateKeyException("race")).thenAnswer(call -> call.getArgument(0));
        assertThat(service.addItem("u1", new AddCartItemRequest("p1", 2)).totalQuantity()).isEqualTo(4);
    }

    @Test
    void retryRevalidatesCatalogAndCannotAddUnavailableProduct() {
        when(carts.findById("u1")).thenReturn(Optional.of(cart(2)), Optional.of(cart(3)));
        when(products.findById("p1")).thenReturn(Optional.of(product), Optional.empty());
        when(carts.save(any())).thenThrow(new OptimisticLockingFailureException("race"));
        assertThatThrownBy(() -> service.addItem("u1", new AddCartItemRequest("p1", 1))).isInstanceOf(ResourceNotFoundException.class);
        verify(carts, times(1)).save(any());
    }

    @Test
    void persistentRaceReturns409AfterBoundedRetries() {
        when(carts.findById("u1")).thenAnswer(call -> Optional.of(cart(2)));
        when(products.findById("p1")).thenReturn(Optional.of(product));
        when(carts.save(any())).thenThrow(new OptimisticLockingFailureException("race"));
        assertThatThrownBy(() -> service.addItem("u1", new AddCartItemRequest("p1", 1))).isInstanceOf(ResourceConflictException.class);
        verify(carts, times(3)).save(any());
    }

    @Test
    void databaseTimeoutNeverReplaysUnknownOutcome() {
        when(products.findById("p1")).thenReturn(Optional.of(product));
        when(carts.save(any())).thenThrow(new DataAccessResourceFailureException("timeout"));
        assertThatThrownBy(() -> service.addItem("u1", new AddCartItemRequest("p1", 1))).isInstanceOf(DataAccessException.class);
        verify(carts, times(1)).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"duplicate", "zero", "nullItems", "owner", "negativeVersion"})
    void malformedStoredCartFailsClosed(String kind) {
        Cart cart = cart(2);
        if (kind.equals("duplicate")) cart.setItems(List.of(new CartItem("p1", 2), new CartItem("p1", 3)));
        if (kind.equals("zero")) cart.setItems(List.of(new CartItem("p1", 0)));
        if (kind.equals("nullItems")) cart.setItems(null);
        if (kind.equals("owner")) cart.setUserId("other");
        if (kind.equals("negativeVersion")) cart.setVersion(-1L);
        when(carts.findById("u1")).thenReturn(Optional.of(cart));
        assertThatThrownBy(() -> service.getCart("u1")).isInstanceOf(ResourceConflictException.class);
        verifyNoInteractions(products);
        verify(carts, never()).save(any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "p 1", "\tp1", "\np1"})
    void badProductIdsAreRejectedBeforeDatabase(String id) {
        assertThatThrownBy(() -> service.addItem("u1", new AddCartItemRequest(id, 1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.removeItem("u1", id)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(carts, products);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 1000, Integer.MAX_VALUE})
    void badQuantitiesAreRejectedBeforeDatabase(int quantity) {
        assertThatThrownBy(() -> service.addItem("u1", new AddCartItemRequest("p1", quantity))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.updateItem("u1", "p1", new UpdateCartItemRequest(quantity))).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(carts, products);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void noOwnerCannotAccessCart(String userId) {
        assertThatThrownBy(() -> service.getCart(userId)).isInstanceOf(BadCredentialsException.class);
        verifyNoInteractions(carts, products);
    }

    private Cart cart(int quantity) {
        return Cart.builder().userId("u1").items(new ArrayList<>(List.of(new CartItem("p1", quantity))))
                .version(1L).createdAt(NOW).build();
    }

    @Test
    void persistedCartWithoutVersionIsRejectedBeforeCatalogOrMutation() {
        Cart legacy = cart(2);
        legacy.setVersion(null);
        when(carts.findById("u1")).thenReturn(Optional.of(legacy));
        assertThatThrownBy(() -> service.getCart("u1")).isInstanceOf(ResourceConflictException.class);
        assertThatThrownBy(() -> service.clearCart("u1")).isInstanceOf(ResourceConflictException.class);
        verify(carts, never()).save(any());
        verifyNoInteractions(products);
    }

    @Test
    void projectionFailureAfterSuccessfulWriteDoesNotReplayIncrement() {
        when(products.findById("p1")).thenReturn(Optional.of(product));
        when(carts.save(any())).thenAnswer(call -> call.getArgument(0));
        when(products.findAllById(any())).thenThrow(new DataAccessResourceFailureException("read timeout"));
        assertThatThrownBy(() -> service.addItem("u1", new AddCartItemRequest("p1", 2)))
                .isInstanceOf(DataAccessResourceFailureException.class);
        verify(carts, times(1)).save(argThat(cart -> cart.getItems().equals(List.of(new CartItem("p1", 2)))));
    }

    @Test
    void mixedCartDoesNotOmitBlockedItemOrReportPartialTotal() {
        Cart cart = cart(4);
        cart.getItems().add(new CartItem("missing", 2));
        when(carts.findById("u1")).thenReturn(Optional.of(cart));
        when(products.findAllById(any())).thenReturn(List.of(product));
        var result = service.getCart("u1");
        assertThat(result.items()).hasSize(2);
        assertThat(result.totalQuantity()).isEqualTo(6);
        assertThat(result.items().getFirst().subtotal()).isEqualByComparingTo("0.4");
        assertThat(result.items().getLast().availability()).isEqualTo(CartItemAvailability.UNAVAILABLE);
        assertThat(result.itemsTotal()).isNull();
        assertThat(result.checkoutReady()).isFalse();
        verify(products, times(1)).findAllById(List.of("p1", "missing"));
        verify(products, never()).findById(anyString());
        verify(carts, never()).save(any());
    }
    private void writableProduct() {
        when(products.findById("p1")).thenReturn(Optional.of(product));
        when(products.findAllById(any())).thenReturn(List.of(product));
        when(carts.save(any())).thenAnswer(call -> call.getArgument(0));
    }
}
