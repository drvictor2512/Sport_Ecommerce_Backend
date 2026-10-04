package backend.controller;


import backend.dto.product.ProductDTO;
import backend.dto.product.ProductRequest;
import backend.dto.user.ApiResponse;
import backend.service.ProductService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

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
    public ResponseEntity<ApiResponse<List<ProductDTO>>> getAllProducts() {
        List<ProductDTO> products = productService.getAllProducts();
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
    public ResponseEntity<ApiResponse<List<ProductDTO>>> getProductsByCategory(@PathVariable String categoryId) {
        return ResponseEntity.ok(ApiResponse.success(productService.getProductsByCategory(categoryId),
                "Lấy sản phẩm theo danh mục thành công"));
    }

    @GetMapping("/subcategory/{subCategoryId}")
    public ResponseEntity<ApiResponse<List<ProductDTO>>> getProductsBySubCategory(@PathVariable String subCategoryId) {
        List<ProductDTO> products = productService.getProductsBySubCategory(subCategoryId);
        return ResponseEntity.ok(
                ApiResponse.success(
                        products,
                        "Lấy sản phẩm theo danh mục con thành công"
                )
        );
    }

    @GetMapping("/search")
    public ResponseEntity<ApiResponse<List<ProductDTO>>> searchProducts(@RequestParam String name) {
        List<ProductDTO> products = productService.searchProducts(name);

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
    deleteProduct(@PathVariable String id) {
        productService.deleteProduct(id);
        return ResponseEntity.ok(
                ApiResponse.success(
                        null,
                        "Xóa sản phẩm thành công"
                )
        );
    }
}
