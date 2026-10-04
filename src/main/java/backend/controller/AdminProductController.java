package backend.controller;

import backend.dto.product.ProductDTO;
import backend.dto.product.AdminProductSearchRequest;
import backend.dto.common.PageResponse;
import jakarta.validation.Valid;
import backend.dto.user.ApiResponse;
import backend.service.ProductService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ModelAttribute;

/** SecurityConfig requires ADMIN for all requests under the admin namespace. */
@RestController
@RequestMapping("/api/admin/products")
public class AdminProductController {
    private final ProductService productService;

    public AdminProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<ProductDTO>>> getProducts(@Valid @ModelAttribute AdminProductSearchRequest request) {
        return ResponseEntity.ok(ApiResponse.success(productService.getAdminProducts(request),
                "Lấy danh sách sản phẩm quản trị thành công"));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<ProductDTO>> getProduct(@PathVariable String id) {
        return ResponseEntity.ok(ApiResponse.success(productService.getAdminProductById(id),
                "Lấy thông tin sản phẩm quản trị thành công"));
    }
}
