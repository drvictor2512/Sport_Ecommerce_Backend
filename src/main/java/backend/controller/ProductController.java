package backend.controller;


import backend.dto.product.ProductDTO;
import backend.dto.product.ProductRequest;
import backend.dto.product.ProductSearchRequest;
import backend.dto.common.PageResponse;
import backend.dto.user.ApiResponse;
import backend.service.ProductService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/products")
public class ProductController {
    @Autowired
    private ProductService productService;
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ProductDTO>>
    createProduct(@Validated(ProductRequest.Create.class) @ModelAttribute ProductRequest request) {
        ProductDTO product = productService.createProduct(request);
        return ResponseEntity.status(201).body(
                ApiResponse.success(
                        product,
                        "Thêm sản phẩm thành công", 201
                )
        );
    }
    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<ProductDTO>>> getAllProducts(@Valid @ModelAttribute ProductSearchRequest request) {
        var products = productService.getAllProducts(request);
        return ResponseEntity.ok(
                ApiResponse.success(
                        products,
                        "Lấy danh sách sản phẩm thành công"
                )
        );
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<ProductDTO>> getProductById(@PathVariable String id) {
        ProductDTO product = productService.getProductById(id);
        return ResponseEntity.ok(
                ApiResponse.success(
                        product,
                        "Lấy thông tin sản phẩm thành công"
                )
        );
    }
    @GetMapping("/category/{categoryId}")
    public ResponseEntity<ApiResponse<PageResponse<ProductDTO>>> getProductsByCategory(@PathVariable String categoryId,
            @Valid @ModelAttribute ProductSearchRequest request) {
        return ResponseEntity.ok(ApiResponse.success(productService.getProductsByCategory(categoryId, request),
                "Lấy sản phẩm theo danh mục thành công"));
    }

    @GetMapping("/subcategory/{subCategoryId}")
    public ResponseEntity<ApiResponse<PageResponse<ProductDTO>>> getProductsBySubCategory(@PathVariable String subCategoryId,
            @Valid @ModelAttribute ProductSearchRequest request) {
        var products = productService.getProductsBySubCategory(subCategoryId, request);
        return ResponseEntity.ok(
                ApiResponse.success(
                        products,
                        "Lấy sản phẩm theo danh mục con thành công"
                )
        );
    }

    @GetMapping("/search")
    public ResponseEntity<ApiResponse<PageResponse<ProductDTO>>> searchProducts(
            @RequestParam @NotBlank(message = "Tên tìm kiếm không được để trống") String name,
            @Valid @ModelAttribute ProductSearchRequest request) {
        request.setName(name);
        var products = productService.searchProducts(request);

        return ResponseEntity.ok(
                ApiResponse.success(
                        products,
                        "Tìm kiếm sản phẩm thành công"
                )
        );
    }
    @PutMapping(value = "/{id}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ProductDTO>> updateProduct(@PathVariable String id, @Valid @ModelAttribute ProductRequest request
    ) {
        ProductDTO product = productService.updateProduct(id, request);
        return ResponseEntity.ok(
                ApiResponse.success(
                        product,
                        "Cập nhật sản phẩm thành công"
                )
        );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>>
    deleteProduct(@PathVariable String id, Authentication authentication) {
        productService.deleteProduct(id, authentication.getName());
        return ResponseEntity.ok(
                ApiResponse.success(
                        null,
                        "Xóa sản phẩm thành công"
                )
        );
    }
}
