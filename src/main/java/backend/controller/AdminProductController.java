package backend.controller;

import backend.dto.product.ProductDTO;
import backend.dto.product.AdminProductSearchRequest;
import backend.dto.common.PageResponse;
import jakarta.validation.Valid;
import backend.dto.user.ApiResponse;
import backend.service.ProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ModelAttribute;

/** SecurityConfig requires ADMIN for all requests under the admin namespace. */
@RestController
@RequestMapping("/api/admin/products")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Thành công")
@Tag(name = "Admin Products", description = "ADMIN: quản lý trạng thái và lịch sử xóa/khôi phục. Các thay đổi lifecycle và audit cùng transaction; lifecycleAudit là metadata gần nhất, audit-events là lịch sử append-only.")
@SecurityRequirement(name = "bearerAuth")
public class AdminProductController {
    private final ProductService productService;

    public AdminProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    @Operation(summary = "Danh sách quản trị", description = "Mặc định gồm mọi trạng thái và sản phẩm đã xóa mềm. includeDeleted=false loại sản phẩm đã xóa; status là filter tùy chọn. lifecycleAudit chỉ có trong response quản trị khi đã phát sinh xóa/khôi phục.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Danh mục/danh mục con dùng để filter không tồn tại")
    public ResponseEntity<ApiResponse<PageResponse<ProductDTO>>> getProducts(@ParameterObject @Valid @ModelAttribute AdminProductSearchRequest request) {
        return ResponseEntity.ok(ApiResponse.success(productService.getAdminProducts(request),
                "Lấy danh sách sản phẩm quản trị thành công"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Chi tiết quản trị", description = "Có thể xem sản phẩm INACTIVE và đã xóa mềm.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy sản phẩm")
    public ResponseEntity<ApiResponse<ProductDTO>> getProduct(@PathVariable String id) {
        return ResponseEntity.ok(ApiResponse.success(productService.getAdminProductById(id),
                "Lấy thông tin sản phẩm quản trị thành công"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Xóa mềm sản phẩm", description = "Giữ document/ảnh, ghi người thực hiện; gọi lặp không thay đổi thời điểm xóa.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy sản phẩm")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Có cập nhật đồng thời")
    public ResponseEntity<ApiResponse<Void>> deleteProduct(@PathVariable String id, Authentication authentication) {
        productService.deleteProduct(id, authentication.getName());
        return ResponseEntity.ok(ApiResponse.success(null, "Xóa sản phẩm thành công"));
    }

    @PostMapping("/{id}/restore")
    @Operation(summary = "Khôi phục sản phẩm", description = "Khôi phục về INACTIVE để ADMIN kiểm tra trước khi mở bán. Danh mục con phải còn tồn tại. Sản phẩm chưa xóa hoặc đã khôi phục trả 409. Tham chiếu danh mục được bảo vệ trong transaction, cần MongoDB replica set/sharded cluster.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy sản phẩm")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Sản phẩm chưa xóa, danh mục con không còn tồn tại hoặc có cập nhật đồng thời")
    public ResponseEntity<ApiResponse<ProductDTO>> restoreProduct(@PathVariable String id, Authentication authentication) {
        return ResponseEntity.ok(ApiResponse.success(productService.restoreProduct(id, authentication.getName()),
                "Khôi phục sản phẩm thành công; sản phẩm đang ngừng bán"));
    }
}
