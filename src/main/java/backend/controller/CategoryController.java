package backend.controller;

import backend.dto.category.CategoryDTO;
import backend.dto.category.CategoryRequest;
import backend.dto.category.SubCategoryDTO;
import backend.dto.category.SubCategoryRequest;
import backend.dto.user.ApiResponse;
import backend.service.CategoryService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    @Autowired
    private CategoryService categoryService;

    @PostMapping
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
    public ResponseEntity<ApiResponse<SubCategoryDTO>> createSubCategory(@PathVariable String categoryId, @Valid @RequestBody SubCategoryRequest request
    ) {
        SubCategoryDTO subCategory = categoryService.createSubCategory(categoryId, request);
        return ResponseEntity.status(201).body(
                ApiResponse.success(subCategory, "Thêm danh mục con thành công", 201
                )
        );
    }
    @PutMapping("/{categoryId}/subcategories/{subCategoryId}")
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
