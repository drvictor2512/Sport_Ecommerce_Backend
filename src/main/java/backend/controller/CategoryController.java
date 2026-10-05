package backend.controller;

import backend.dto.category.CategoryDTO;
import backend.dto.category.CategoryRequest;
import backend.dto.category.SubCategoryDTO;
import backend.dto.category.SubCategoryRequest;
import backend.dto.user.ApiResponse;
import backend.service.CategoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/categories")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Thành công")
@Tag(name = "Categories", description = "Đọc công khai; quản lý danh mục/danh mục con yêu cầu ADMIN")
public class CategoryController {

    @Autowired
    private CategoryService categoryService;

    @PostMapping
    @Operation(summary = "Tạo danh mục (ADMIN)", description = "Tên duy nhất sau chuẩn hóa khoảng trắng và hoa/thường. ID danh mục con mới do hệ thống tạo.")
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Đã tạo danh mục")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Tên danh mục đã tồn tại")
    public ResponseEntity<ApiResponse<CategoryDTO>> createCategory(@Valid @RequestBody CategoryRequest request) {
        CategoryDTO category = categoryService.createCategory(request);
        return ResponseEntity.status(201).body(
                ApiResponse.success(
                        category,
                        "Thêm danh mục thành công", 201
                )
        );
    }
    @GetMapping
    @Operation(summary = "Danh sách danh mục", description = "Trả List kèm danh mục con, chưa phân trang.")
    public ResponseEntity<ApiResponse<List<CategoryDTO>>> getAllCategories() {
        List<CategoryDTO> categories = categoryService.getAllCategories();
        return ResponseEntity.ok(
                ApiResponse.success(
                        categories,
                        "Lấy danh sách danh mục thành công"
                )
        );
    }

    @GetMapping("/{id}")
    @Operation(summary = "Chi tiết danh mục")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy danh mục")
    public ResponseEntity<ApiResponse<CategoryDTO>> getCategoryById(@PathVariable String id) {
        CategoryDTO category = categoryService.getCategoryById(id);
        return ResponseEntity.ok(
                ApiResponse.success(
                        category,
                        "Lấy thông tin danh mục thành công"
                )
        );
    }

    @PutMapping("/{id}")
    @Operation(summary = "Cập nhật danh mục (ADMIN)", description = "Bỏ subCategories hoặc null để giữ danh sách cũ; gửi danh sách để thay thế. Gửi id của danh mục con khi đổi tên để giữ quan hệ. Không bỏ danh mục con đang có sản phẩm, kể cả xóa mềm. Khi bỏ child, dùng transaction MongoDB replica set/sharded cluster để bảo vệ tham chiếu; version cũ trả 409.")
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy danh mục")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Trùng tên danh mục hoặc có cập nhật đồng thời")
    public ResponseEntity<ApiResponse<CategoryDTO>> updateCategory(@PathVariable String id, @Valid @RequestBody CategoryRequest request) {
        CategoryDTO category = categoryService.updateCategory(id, request);
        return ResponseEntity.ok(
                ApiResponse.success(
                        category,
                        "Cập nhật danh mục thành công"
                )
        );
    }
    @DeleteMapping("/{id}")
    @Operation(summary = "Xóa danh mục không có sản phẩm (ADMIN)", description = "Xóa document. Trả 400 khi còn sản phẩm ở danh mục con, kể cả đã xóa mềm; cần khôi phục và chuyển chúng sang danh mục khác trước. Kiểm tra tham chiếu và xóa trong transaction MongoDB replica set/sharded cluster; version cũ trả 409.")
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Danh mục còn sản phẩm")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy danh mục")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Có cập nhật đồng thời")
    public ResponseEntity<ApiResponse<Void>> deleteCategory(@PathVariable String id) {
        categoryService.deleteCategory(id);
        return ResponseEntity.ok(
                ApiResponse.success(
                        null,
                        "Xóa danh mục thành công"
                )
        );
    }
    @PostMapping("/{categoryId}/subcategories")
    @Operation(summary = "Thêm danh mục con (ADMIN)", description = "Không gửi id; hệ thống tạo UUID. Tên phải duy nhất trong danh mục cha.")
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Đã tạo danh mục con")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy danh mục cha")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Có cập nhật đồng thời")
    public ResponseEntity<ApiResponse<SubCategoryDTO>> createSubCategory(@PathVariable String categoryId, @Valid @RequestBody SubCategoryRequest request
    ) {
        SubCategoryDTO subCategory = categoryService.createSubCategory(categoryId, request);
        return ResponseEntity.status(201).body(
                ApiResponse.success(subCategory, "Thêm danh mục con thành công", 201
                )
        );
    }
    @PutMapping("/{categoryId}/subcategories/{subCategoryId}")
    @Operation(summary = "Đổi tên danh mục con (ADMIN)", description = "Giữ nguyên ID để không làm mất liên kết sản phẩm. Nếu gửi id trong body thì phải khớp đường dẫn.")
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy danh mục cha/con")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Có cập nhật đồng thời")
    public ResponseEntity<ApiResponse<SubCategoryDTO>> updateSubCategory(
            @PathVariable String categoryId,
            @PathVariable String subCategoryId,
            @Valid @RequestBody SubCategoryRequest request
    ) {
        SubCategoryDTO subCategory = categoryService.updateSubCategory(categoryId, subCategoryId, request);
        return ResponseEntity.ok(
                ApiResponse.success(
                        subCategory,
                        "Cập nhật danh mục con thành công"
                )
        );
    }
    @DeleteMapping("/{categoryId}/subcategories/{subCategoryId}")
    @Operation(summary = "Xóa danh mục con không có sản phẩm (ADMIN)", description = "Trả 400 khi còn sản phẩm tham chiếu, kể cả đã xóa mềm. Kiểm tra và bỏ child trong transaction MongoDB replica set/sharded cluster; version cũ trả 409.")
    @SecurityRequirement(name = "bearerAuth")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Danh mục con còn sản phẩm")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy danh mục cha/con")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Có cập nhật đồng thời")
    public ResponseEntity<ApiResponse<Void>> deleteSubCategory(@PathVariable String categoryId, @PathVariable String subCategoryId) {
        categoryService.deleteSubCategory(categoryId, subCategoryId);
        return ResponseEntity.ok(
                ApiResponse.success(
                        null,
                        "Xóa danh mục con thành công"
                )
        );
    }
}
