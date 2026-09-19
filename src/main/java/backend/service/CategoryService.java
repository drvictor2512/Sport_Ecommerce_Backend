package backend.service;

import backend.dto.category.CategoryDTO;
import backend.dto.category.CategoryRequest;
import backend.dto.category.SubCategoryDTO;
import backend.dto.category.SubCategoryRequest;
import backend.model.Category;
import backend.model.SubCategory;
import backend.repository.CategoryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class CategoryService {

    @Autowired
    private CategoryRepository categoryRepository;

    public CategoryDTO createCategory(CategoryRequest request) {

        if (categoryRepository.existsByName(request.getName())) {
            throw new IllegalArgumentException("Tên danh mục đã tồn tại");
        }

        List<SubCategory> subCategories = request.getSubCategories()
                .stream()
                .map(subCategory -> SubCategory.builder()
                        .id(UUID.randomUUID().toString())
                        .name(subCategory.getName())
                        .build())
                .toList();

        Category category = Category.builder()
                .name(request.getName())
                .description(request.getDescription())
                .subCategories(subCategories)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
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
                        new IllegalArgumentException(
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
                        new IllegalArgumentException(
                                "Không tìm thấy danh mục"
                        )
                );

        List<SubCategory> subCategories = request.getSubCategories()
                .stream()
                .map(subCategory -> SubCategory.builder()
                        .id(UUID.randomUUID().toString())
                        .name(subCategory.getName())
                        .build())
                .toList();

        category.setName(request.getName());
        category.setDescription(request.getDescription());
        category.setSubCategories(subCategories);
        category.setUpdatedAt(LocalDateTime.now());

        return convertToDTO(categoryRepository.save(category));
    }

    public void deleteCategory(String id) {

        if (!categoryRepository.existsById(id)) {
            throw new IllegalArgumentException(
                    "Không tìm thấy danh mục"
            );
        }

        categoryRepository.deleteById(id);
    }
    public SubCategoryDTO createSubCategory(String categoryId, SubCategoryRequest request) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Không tìm thấy danh mục")
                );

        boolean exists = category.getSubCategories()
                .stream()
                .anyMatch(subCategory ->
                        subCategory.getName().equalsIgnoreCase(request.getName())
                );

        if (exists) {
            throw new IllegalArgumentException("Tên danh mục con đã tồn tại");
        }

        SubCategory subCategory = SubCategory.builder()
                .id(UUID.randomUUID().toString())
                .name(request.getName())
                .build();
        category.getSubCategories().add(subCategory);
        category.setUpdatedAt(LocalDateTime.now());
        categoryRepository.save(category);
        return SubCategoryDTO.builder()
                .id(subCategory.getId())
                .name(subCategory.getName())
                .build();
    }
    public SubCategoryDTO updateSubCategory(String categoryId, String subCategoryId, SubCategoryRequest request) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Không tìm thấy danh mục")
                );

        SubCategory subCategory = category.getSubCategories()
                .stream()
                .filter(item ->
                        item.getId().equals(subCategoryId)
                )
                .findFirst()
                .orElseThrow(() ->
                        new IllegalArgumentException("Không tìm thấy danh mục con")
                );

        subCategory.setName(request.getName());
        category.setUpdatedAt(LocalDateTime.now());
        categoryRepository.save(category);
        return SubCategoryDTO.builder()
                .id(subCategory.getId())
                .name(subCategory.getName())
                .build();
    }
    public void deleteSubCategory(String categoryId, String subCategoryId) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Không tìm thấy danh mục")
                );

        boolean removed = category.getSubCategories()
                .removeIf(item ->
                        item.getId().equals(subCategoryId)
                );

        if (!removed) {
            throw new IllegalArgumentException("Không tìm thấy danh mục con");
        }
        category.setUpdatedAt(LocalDateTime.now());
        categoryRepository.save(category);
    }
    private CategoryDTO convertToDTO(Category category) {

        List<SubCategoryDTO> subCategories = category.getSubCategories()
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