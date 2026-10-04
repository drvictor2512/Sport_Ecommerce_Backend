package backend.controller;

import backend.dto.cart.*;
import backend.dto.user.ApiResponse;
import backend.service.CartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/cart")
@Tag(name = "Cart", description = "Giỏ của user theo JWT; tối đa 100 sản phẩm và 999 đơn vị/item. Không giữ tồn kho.")
@SecurityRequirement(name = "bearerAuth")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Giỏ hiện tại kèm giá/tình trạng catalog")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Vượt giới hạn giỏ/tồn kho, dữ liệu giỏ sai/thiếu version hoặc tranh chấp cập nhật sau 3 lần thử")
public class CartController {
    private final CartService carts;
    public CartController(CartService carts) { this.carts = carts; }

    @GetMapping
    @Operation(summary = "Xem giỏ của mình", description = "Chưa có giỏ trả giỏ rỗng, không tạo document khi GET. Lấy lại giá/tồn kho theo batch. Item lỗi vẫn hiển thị với cảnh báo; itemsTotal=null nếu có item không xác định được giá. checkoutReady chỉ là gợi ý, không xác nhận giữ kho.")
    public ApiResponse<CartDTO> get(Authentication authentication) {
        return ApiResponse.success(carts.getCart(authentication.getName()), "Lấy giỏ hàng thành công");
    }

    @PostMapping("/items")
    @Operation(summary = "Thêm sản phẩm vào giỏ", description = "quantity được cộng vào item có sẵn. Sản phẩm phải ACTIVE, chưa xóa, giá hợp lệ và đủ kho cho số lượng sau cộng. Không nhận userId, giá, discount hoặc total. POST không idempotent: gửi lại request thành công sẽ cộng thêm lần nữa.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Sản phẩm không tồn tại hoặc không còn hiển thị công khai")
    public ApiResponse<CartDTO> add(@Valid @RequestBody AddCartItemRequest request, Authentication authentication) {
        return ApiResponse.success(carts.addItem(authentication.getName(), request), "Đã thêm sản phẩm vào giỏ");
    }

    @PutMapping("/items/{productId}")
    @Operation(summary = "Đặt số lượng của item", description = "quantity là số lượng cuối (1–999), không phải cộng thêm. Chỉ tăng khi sản phẩm còn được bán và đủ kho; giảm số lượng vẫn được phép với item lỗi để khách xử lý. Gửi lại cùng số lượng không thay đổi giỏ nếu không có writer xen kẽ. Khi đọc lại sau xung đột mà item đã bị xóa/clear và không còn trong giỏ, trả 404, không tự tạo lại item. Muốn xóa dùng DELETE.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Item không có trong giỏ hoặc sản phẩm không khả dụng khi tăng số lượng")
    public ApiResponse<CartDTO> update(@PathVariable String productId, @Valid @RequestBody UpdateCartItemRequest request,
                                       Authentication authentication) {
        return ApiResponse.success(carts.updateItem(authentication.getName(), productId, request), "Đã cập nhật số lượng");
    }

    @DeleteMapping("/items/{productId}")
    @Operation(summary = "Xóa item khỏi giỏ", description = "Có thể xóa item ngừng bán/đã xóa khỏi catalog. Gọi lại khi item không có vẫn trả 200, không tạo giỏ mới.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "productId sai định dạng")
    public ApiResponse<CartDTO> remove(@PathVariable String productId, Authentication authentication) {
        return ApiResponse.success(carts.removeItem(authentication.getName(), productId), "Đã xóa sản phẩm khỏi giỏ");
    }

    @DeleteMapping
    @Operation(summary = "Làm trống giỏ", description = "Xóa toàn bộ item nhưng giữ document/version để chống race xóa/tạo lại. Giỏ đã rỗng hoặc chưa có vẫn trả 200.")
    public ApiResponse<CartDTO> clear(Authentication authentication) {
        return ApiResponse.success(carts.clearCart(authentication.getName()), "Đã làm trống giỏ hàng");
    }
}
