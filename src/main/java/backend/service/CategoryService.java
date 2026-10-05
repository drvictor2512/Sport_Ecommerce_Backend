package backend.service;

import backend.dto.category.CategoryDTO;
import backend.dto.category.CategoryRequest;
import backend.dto.category.SubCategoryDTO;
import backend.dto.category.SubCategoryRequest;
import backend.model.Category;
import backend.model.SubCategory;
import backend.exception.ResourceConflictException;
import backend.exception.ResourceNotFoundException;
import backend.util.CatalogText;
import backend.repository.CategoryRepository;
import backend.repository.ProductRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class CategoryService {

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private CatalogReferenceWrites referenceWrites;

    public CategoryDTO createCategory(CategoryRequest request) {

        String name = CatalogText.categoryName(request.getName());
        ensureUniqueName(name, null);

        List<SubCategory> subCategories = resolveSubCategories(List.of(), request.getSubCategories());

        Category category = Category.builder()
                .name(name)
                .nameKey(CatalogText.categoryKey(name))
                .description(request.getDescription())
                .subCategories(subCategories)
                .createdAt(LocalDateTime.now(java.time.ZoneOffset.UTC))
                .updatedAt(LocalDateTime.now(java.time.ZoneOffset.UTC))
                .build();

        return convertToDTO(categoryRepository.save(category));
    }

    public List<CategoryDTO> getAllCategories() {

        return categoryRepository.findAll()
                .stream()
                .map(this::convertToDTO)
                .toList();
    }

    public CategoryDTO getCategoryById(String id) {

        Category category = categoryRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy danh mục"
                        )
                );

        return convertToDTO(category);
    }

    public CategoryDTO updateCategory(
            String id,
            CategoryRequest request
    ) {

        Category category = categoryRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy danh mục"
                        )
                );

        String name = CatalogText.categoryName(request.getName());
        ensureUniqueName(name, category.getId());

        List<SubCategory> existing = subCategoriesOf(category);
        List<SubCategory> subCategories = resolveSubCategories(existing, request.getSubCategories());
        Set<String> retainedIds = new HashSet<>();
        subCategories.forEach(subCategory -> retainedIds.add(subCategory.getId()));
        List<String> removedIds = existing.stream()
                .map(SubCategory::getId)
                .filter(subCategoryId -> !retainedIds.contains(subCategoryId))
                .toList();
        ensureNoProducts(removedIds, "Không thể bỏ danh mục con đang có sản phẩm");

        category.setName(name);
        category.setNameKey(CatalogText.categoryKey(name));
        category.setDescription(request.getDescription());
        category.setSubCategories(subCategories);
        category.setUpdatedAt(LocalDateTime.now(java.time.ZoneOffset.UTC));

        return convertToDTO(removedIds.isEmpty() ? categoryRepository.save(category)
                : referenceWrites.saveCategoryRemovingChildren(category, removedIds));
    }

    public void deleteCategory(String id) {

        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy danh mục"));
        List<String> subCategoryIds = subCategoriesOf(category).stream()
                .map(SubCategory::getId)
                .toList();
        ensureNoProducts(subCategoryIds, "Không thể xóa danh mục đang có sản phẩm");

        referenceWrites.deleteCategory(category);
    }
    public SubCategoryDTO createSubCategory(String categoryId, SubCategoryRequest request) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Không tìm thấy danh mục")
                );

        if (request.getId() != null) {
            throw new IllegalArgumentException("ID danh mục con do hệ thống tạo khi thêm mới");
        }
        String name = requireSubCategoryName(request);
        List<SubCategory> subCategories = new ArrayList<>(subCategoriesOf(category));
        boolean exists = subCategories
                .stream()
                .anyMatch(subCategory ->
                        CatalogText.categoryKey(subCategory.getName()).equals(CatalogText.categoryKey(name))
                );

        if (exists) {
            throw new IllegalArgumentException("Tên danh mục con đã tồn tại");
        }

        SubCategory subCategory = SubCategory.builder()
                .id(UUID.randomUUID().toString())
                .name(name)
                .build();
        subCategories.add(subCategory);
        category.setSubCategories(subCategories);
        category.setUpdatedAt(LocalDateTime.now(java.time.ZoneOffset.UTC));
        categoryRepository.save(category);
        return SubCategoryDTO.builder()
                .id(subCategory.getId())
                .name(subCategory.getName())
                .build();
    }
    public SubCategoryDTO updateSubCategory(String categoryId, String subCategoryId, SubCategoryRequest request) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Không tìm thấy danh mục")
                );

        SubCategory subCategory = subCategoriesOf(category)
                .stream()
                .filter(item ->
                        item.getId().equals(subCategoryId)
                )
                .findFirst()
                .orElseThrow(() ->
                        new ResourceNotFoundException("Không tìm thấy danh mục con")
                );

        if (request.getId() != null && !request.getId().equals(subCategoryId)) {
            throw new IllegalArgumentException("ID danh mục con không khớp với đường dẫn");
        }
        String name = requireSubCategoryName(request);
        boolean exists = subCategoriesOf(category).stream()
                .anyMatch(item -> !item.getId().equals(subCategoryId)
                        && CatalogText.categoryKey(item.getName()).equals(CatalogText.categoryKey(name)));
        if (exists) {
            throw new IllegalArgumentException("Tên danh mục con đã tồn tại");
        }
        subCategory.setName(name);
        category.setUpdatedAt(LocalDateTime.now(java.time.ZoneOffset.UTC));
        categoryRepository.save(category);
        return SubCategoryDTO.builder()
                .id(subCategory.getId())
                .name(subCategory.getName())
                .build();
    }
    public void deleteSubCategory(String categoryId, String subCategoryId) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Không tìm thấy danh mục")
                );

        List<SubCategory> subCategories = new ArrayList<>(subCategoriesOf(category));
        boolean exists = subCategories.stream().anyMatch(item -> item.getId().equals(subCategoryId));
        if (!exists) {
            throw new ResourceNotFoundException("Không tìm thấy danh mục con");
        }
        ensureNoProducts(List.of(subCategoryId), "Không thể xóa danh mục con đang có sản phẩm");
        subCategories.removeIf(item -> item.getId().equals(subCategoryId));
        category.setSubCategories(subCategories);
        category.setUpdatedAt(LocalDateTime.now(java.time.ZoneOffset.UTC));
        referenceWrites.saveCategoryRemovingChildren(category, List.of(subCategoryId));
    }
    private List<SubCategory> resolveSubCategories(List<SubCategory> existing, List<SubCategoryRequest> requests) {
        if (requests == null) {
            return new ArrayList<>(existing);
        }

        List<SubCategory> result = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (SubCategoryRequest request : requests) {
            String name = requireSubCategoryName(request);
            if (!names.add(CatalogText.categoryKey(name))) {
                throw new IllegalArgumentException("Tên danh mục con đã tồn tại");
            }

            String id;
            if (request.getId() != null) {
                // An explicit ID may only refer to a subcategory of this category.
                id = existing.stream()
                        .filter(item -> item.getId().equals(request.getId()))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("Danh mục con không thuộc danh mục này"))
                        .getId();
            } else {
                // Preserve IDs for older clients that only send unchanged names.
                id = existing.stream()
                        .filter(item -> CatalogText.categoryKey(item.getName()).equals(CatalogText.categoryKey(name)))
                        .findFirst()
                        .map(SubCategory::getId)
                        .orElseGet(() -> UUID.randomUUID().toString());
            }
            if (!ids.add(id)) {
                throw new IllegalArgumentException("ID danh mục con bị lặp trong yêu cầu");
            }
            result.add(SubCategory.builder().id(id).name(name).build());
        }
        return result;
    }

    private String requireSubCategoryName(SubCategoryRequest request) {
        if (request == null || request.getName() == null || request.getName().isBlank()) {
            throw new IllegalArgumentException("Tên danh mục con không được để trống");
        }
        return CatalogText.categoryName(request.getName());
    }

    private List<SubCategory> subCategoriesOf(Category category) {
        return category.getSubCategories() == null ? List.of() : category.getSubCategories();
    }

    private void ensureNoProducts(List<String> subCategoryIds, String message) {
        if (!subCategoryIds.isEmpty() && productRepository.existsBySubCategoryIdIn(subCategoryIds)) {
            throw new IllegalArgumentException(message + ", kể cả sản phẩm đã xóa mềm. Cần khôi phục và chuyển sản phẩm sang danh mục khác trước");
        }
    }

    private void ensureUniqueName(String name, String excludedId) {
        if (categoryRepository.existsByNameKeyAndIdNot(CatalogText.categoryKey(name), excludedId)
                || categoryRepository.existsByNormalizedNameExcludingId(CatalogText.exactTrimmedRegex(name), excludedId)) {
            throw new ResourceConflictException("Tên danh mục đã tồn tại");
        }
    }

    private CategoryDTO convertToDTO(Category category) {

        List<SubCategoryDTO> subCategories = subCategoriesOf(category)
                        .stream()
                        .map(subCategory ->
                                SubCategoryDTO.builder()
                                        .id(subCategory.getId())
                                        .name(subCategory.getName())
                                        .build()
                        )
                        .toList();

        return CategoryDTO.builder()
                .id(category.getId())
                .name(category.getName())
                .description(category.getDescription())
                .subCategories(subCategories)
                .createdAt(category.getCreatedAt())
                .updatedAt(category.getUpdatedAt())
                .build();
    }
}
