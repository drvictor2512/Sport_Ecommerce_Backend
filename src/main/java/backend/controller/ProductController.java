package backend.controller;


import backend.dto.product.ProductDTO;
import backend.dto.product.ProductRequest;
import backend.dto.product.ProductSearchRequest;
import backend.dto.common.PageResponse;
import backend.dto.user.ApiResponse;
import backend.service.ProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.annotations.ParameterObject;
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
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Thành công")
@Tag(name = "Products", description = "Catalog công khai; ghi cần ADMIN. Create/update/delete có kiểm tra version và transaction, cần MongoDB replica set/sharded cluster. Upload bên ngoài transaction.")
public class ProductController {
    @Autowired
    private ProductService productService;
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Tạo sản phẩm (ADMIN)", description = "Multipart: cần 1–6 ảnh, các field thông tin sản phẩm bắt buộc. subCategoryId phải tồn tại. Kiểm tra danh mục và ghi sản phẩm trong transaction; cần MongoDB replica set/sharded cluster. Upload ảnh nằm ngoài transaction.")
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Đã tạo sản phẩm")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "413", description = "Vượt dung lượng upload")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "502", description = "Dịch vụ ảnh không khả dụng")
    public ResponseEntity<ApiResponse<ProductDTO>>
    createProduct(@Validated(ProductRequest.Create.class) @ModelAttribute ProductRequest request, Authentication authentication) {
        ProductDTO product = productService.createProduct(request, authentication.getName());
        return ResponseEntity.status(201).body(
                ApiResponse.success(
                        product,
                        "Thêm sản phẩm thành công", 201
                )
        );
    }
    @GetMapping
    @Operation(summary = "Danh sách sản phẩm công khai", description = "Chỉ ACTIVE và OUT_OF_STOCK chưa xóa mềm, kể cả khi gọi bằng ADMIN. Hết hàng vẫn hiển thị. Filter kết hợp bằng AND; kết quả nằm trong data.content.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Danh mục/danh mục con dùng để filter không tồn tại")
    public ResponseEntity<ApiResponse<PageResponse<ProductDTO>>> getAllProducts(@ParameterObject @Valid @ModelAttribute ProductSearchRequest request) {
        var products = productService.getAllProducts(request);
        return ResponseEntity.ok(
                ApiResponse.success(
                        products,
                        "Lấy danh sách sản phẩm thành công"
                )
        );
    }

    @GetMapping("/{id}")
    @Operation(summary = "Chi tiết sản phẩm công khai")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tồn tại, INACTIVE hoặc đã xóa mềm")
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
    @Operation(summary = "Sản phẩm thuộc danh mục", description = "categoryId trên đường dẫn là bắt buộc và không được khác categoryId trong query. Áp dụng cùng quy tắc hiển thị và phân trang của catalog công khai.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Danh mục dùng để filter không tồn tại")
    public ResponseEntity<ApiResponse<PageResponse<ProductDTO>>> getProductsByCategory(@PathVariable String categoryId,
            @ParameterObject @Valid @ModelAttribute ProductSearchRequest request) {
        return ResponseEntity.ok(ApiResponse.success(productService.getProductsByCategory(categoryId, request),
                "Lấy sản phẩm theo danh mục thành công"));
    }

    @GetMapping("/subcategory/{subCategoryId}")
    @Operation(summary = "Sản phẩm thuộc danh mục con", description = "subCategoryId trên đường dẫn không được khác subCategoryId trong query. Áp dụng cùng quy tắc catalog công khai.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Danh mục/danh mục con dùng để filter không tồn tại")
    public ResponseEntity<ApiResponse<PageResponse<ProductDTO>>> getProductsBySubCategory(@PathVariable String subCategoryId,
            @ParameterObject @Valid @ModelAttribute ProductSearchRequest request) {
        var products = productService.getProductsBySubCategory(subCategoryId, request);
        return ResponseEntity.ok(
                ApiResponse.success(
                        products,
                        "Lấy sản phẩm theo danh mục con thành công"
                )
        );
    }

    @GetMapping("/search")
    @Operation(summary = "Tìm sản phẩm theo tên", description = "name bắt buộc và không được trống. Tìm chuỗi con không phân biệt hoa/thường, không thực thi regex do client gửi.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Danh mục/danh mục con dùng để filter không tồn tại")
    public ResponseEntity<ApiResponse<PageResponse<ProductDTO>>> searchProducts(
            @RequestParam @NotBlank(message = "Tên tìm kiếm không được để trống") String name,
            @ParameterObject @Valid @ModelAttribute ProductSearchRequest request) {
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
    @Operation(summary = "Cập nhật sản phẩm (ADMIN)", description = "Gửi đủ field bắt buộc, không phải PATCH. Bỏ images để giữ ảnh cũ; gửi ảnh mới để thay toàn bộ bộ ảnh. Không cập nhật sản phẩm đã xóa mềm. Transaction bảo vệ tham chiếu danh mục, cần MongoDB replica set/sharded cluster; xung đột version trả 409 để tải lại.")
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy sản phẩm")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Sản phẩm đã xóa mềm hoặc có cập nhật đồng thời")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "413", description = "Vượt dung lượng upload")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "502", description = "Dịch vụ ảnh không khả dụng")
    public ResponseEntity<ApiResponse<ProductDTO>> updateProduct(@PathVariable String id, @Valid @ModelAttribute ProductRequest request, Authentication authentication
    ) {
        ProductDTO product = productService.updateProduct(id, request, authentication.getName());
        return ResponseEntity.ok(
                ApiResponse.success(
                        product,
                        "Cập nhật sản phẩm thành công"
                )
        );
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Xóa mềm sản phẩm (ADMIN)", description = "Giữ document và ảnh để có thể khôi phục. Xóa lại sản phẩm đã xóa mềm là thao tác an toàn, không tạo lần xóa mới.")
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy sản phẩm")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Có cập nhật đồng thời")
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
