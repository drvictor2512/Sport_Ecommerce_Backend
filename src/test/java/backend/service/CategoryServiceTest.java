package backend.service;

import backend.dto.category.CategoryDTO;
import backend.dto.category.CategoryRequest;
import backend.dto.category.SubCategoryDTO;
import backend.dto.category.SubCategoryRequest;
import backend.model.Category;
import backend.model.SubCategory;
import backend.repository.CategoryRepository;
import backend.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {
    private static final LocalDateTime ORIGINAL_TIMESTAMP = LocalDateTime.of(2026, 1, 1, 0, 0);
    @Mock
    private CategoryRepository categoryRepository;
    @Mock
    private ProductRepository productRepository;
    @InjectMocks
    private CategoryService categoryService;

    private Category category;

    @BeforeEach
    void setUp() {
        // List.of deliberately exercises updates to an immutable source list too.
        category = Category.builder()
                .id("category-id").name("Sports").description("Original description")
                .subCategories(List.of(
                        new SubCategory("tennis-id", "Tennis"),
                        new SubCategory("football-id", "Football")))
                .createdAt(ORIGINAL_TIMESTAMP).updatedAt(ORIGINAL_TIMESTAMP).build();
    }

    @Test
    void renamingAndReorderingSubcategoriesPreservesProductReferenceIds() {
        stubCategory();
        stubSave();
        CategoryRequest request = updateRequest(List.of(
                new SubCategoryRequest("football-id", "Soccer"),
                new SubCategoryRequest("tennis-id", "Racket sports")));

        CategoryDTO result = categoryService.updateCategory(category.getId(), request);

        assertEquals("football-id", result.getSubCategories().get(0).getId());
        assertEquals("Soccer", result.getSubCategories().get(0).getName());
        assertEquals("tennis-id", result.getSubCategories().get(1).getId());
        assertEquals("Racket sports", result.getSubCategories().get(1).getName());
        assertEquals(ORIGINAL_TIMESTAMP, result.getCreatedAt());
        assertNotEquals(ORIGINAL_TIMESTAMP, result.getUpdatedAt());
        verifyNoInteractions(productRepository);
    }

    @Test
    void metadataOnlyUpdateKeepsExistingSubcategories() {
        stubCategory();
        stubSave();

        CategoryDTO result = categoryService.updateCategory(category.getId(), updateRequest(null));

        assertEquals("Updated sports", result.getName());
        assertEquals("Updated description", result.getDescription());
        assertEquals(List.of("tennis-id", "football-id"),
                result.getSubCategories().stream().map(item -> item.getId()).toList());
        verifyNoInteractions(productRepository);
    }

    @Test
    void oldNameOnlyPayloadPreservesIdsIgnoringCaseAndWhitespace() {
        stubCategory();
        stubSave();

        CategoryDTO result = categoryService.updateCategory(category.getId(), updateRequest(List.of(
                new SubCategoryRequest(" tennis "), new SubCategoryRequest("FOOTBALL"))));

        assertEquals("tennis-id", result.getSubCategories().get(0).getId());
        assertEquals("tennis", result.getSubCategories().get(0).getName());
        assertEquals("football-id", result.getSubCategories().get(1).getId());
        verifyNoInteractions(productRepository);
    }

    @Test
    void newSubcategoryGetsServerGeneratedIdWhileExistingIdsStayStable() {
        stubCategory();
        stubSave();

        CategoryDTO result = categoryService.updateCategory(category.getId(), updateRequest(List.of(
                new SubCategoryRequest("tennis-id", "Tennis"),
                new SubCategoryRequest("football-id", "Football"),
                new SubCategoryRequest("Basketball"))));

        String newId = result.getSubCategories().get(2).getId();
        assertDoesNotThrow(() -> UUID.fromString(newId));
        assertNotEquals("tennis-id", newId);
        assertNotEquals("football-id", newId);
        verifyNoInteractions(productRepository);
    }

    @Test
    void unusedSubcategoryCanBeRemovedDuringUpdate() {
        stubCategory();
        stubSave();

        CategoryDTO result = categoryService.updateCategory(category.getId(), updateRequest(List.of(
                new SubCategoryRequest("tennis-id", "Tennis"))));

        assertEquals(1, result.getSubCategories().size());
        assertEquals("tennis-id", result.getSubCategories().getFirst().getId());
        verify(productRepository).existsBySubCategoryIdIn(List.of("football-id"));
        verify(categoryRepository).save(category);
    }

    @Test
    void usedSubcategoryCannotBeRemovedDuringUpdateAndNothingIsMutated() {
        stubCategory();
        when(productRepository.existsBySubCategoryIdIn(List.of("football-id"))).thenReturn(true);

        assertThrows(IllegalArgumentException.class, () -> categoryService.updateCategory(category.getId(),
                updateRequest(List.of(new SubCategoryRequest("tennis-id", "Renamed tennis")))));

        assertOriginalCategoryUnchanged();
    }

    @Test
    void emptyListCannotRemoveAllSubcategoriesWhenProductsExist() {
        stubCategory();
        when(productRepository.existsBySubCategoryIdIn(List.of("tennis-id", "football-id"))).thenReturn(true);

        assertThrows(IllegalArgumentException.class,
                () -> categoryService.updateCategory(category.getId(), updateRequest(List.of())));

        assertOriginalCategoryUnchanged();
    }

    @Test
    void emptyListCanRemoveAllUnusedSubcategories() {
        stubCategory();
        stubSave();

        CategoryDTO result = categoryService.updateCategory(category.getId(), updateRequest(List.of()));

        assertTrue(result.getSubCategories().isEmpty());
        verify(productRepository).existsBySubCategoryIdIn(List.of("tennis-id", "football-id"));
    }

    @Test
    void nameOnlyRenameCannotSilentlyReplaceUsedSubcategory() {
        stubCategory();
        when(productRepository.existsBySubCategoryIdIn(List.of("tennis-id"))).thenReturn(true);

        assertThrows(IllegalArgumentException.class, () -> categoryService.updateCategory(category.getId(),
                updateRequest(List.of(new SubCategoryRequest("Racket sports"), new SubCategoryRequest("Football")))));

        assertOriginalCategoryUnchanged();
    }

    @Test
    void foreignOrUnknownIdCannotBeAttachedToCategory() {
        stubCategory();

        assertThrows(IllegalArgumentException.class, () -> categoryService.updateCategory(category.getId(),
                updateRequest(List.of(new SubCategoryRequest("foreign-id", "Tennis")))));

        assertOriginalCategoryUnchanged();
        verifyNoInteractions(productRepository);
    }

    @Test
    void duplicateIdsAreRejectedBeforeMutatingCategory() {
        stubCategory();

        assertThrows(IllegalArgumentException.class, () -> categoryService.updateCategory(category.getId(),
                updateRequest(List.of(new SubCategoryRequest("tennis-id", "Tennis"),
                        new SubCategoryRequest("tennis-id", "Another name")))));

        assertOriginalCategoryUnchanged();
        verifyNoInteractions(productRepository);
    }

    @Test
    void duplicateNamesAreRejectedIgnoringCaseAndWhitespace() {
        stubCategory();

        assertThrows(IllegalArgumentException.class, () -> categoryService.updateCategory(category.getId(),
                updateRequest(List.of(new SubCategoryRequest("tennis-id", "Tennis"),
                        new SubCategoryRequest("football-id", " tennis ")))));

        assertOriginalCategoryUnchanged();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    void blankSubcategoryNamesAreRejected(String name) {
        stubCategory();

        assertThrows(IllegalArgumentException.class, () -> categoryService.updateCategory(category.getId(),
                updateRequest(List.of(new SubCategoryRequest("tennis-id", name)))));

        assertOriginalCategoryUnchanged();
    }

    @Test
    void categoryWithProductsCannotBeDeleted() {
        stubCategory();
        when(productRepository.existsBySubCategoryIdIn(List.of("tennis-id", "football-id"))).thenReturn(true);

        assertThrows(IllegalArgumentException.class, () -> categoryService.deleteCategory(category.getId()));

        verify(categoryRepository, never()).deleteById(any());
        assertOriginalCategoryUnchanged();
    }

    @Test
    void categoryWithoutProductsCanBeDeleted() {
        stubCategory();

        categoryService.deleteCategory(category.getId());

        verify(productRepository).existsBySubCategoryIdIn(List.of("tennis-id", "football-id"));
        verify(categoryRepository).deleteById(category.getId());
    }

    @Test
    void missingCategoryCannotBeDeleted() {
        when(categoryRepository.findById("missing-id")).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> categoryService.deleteCategory("missing-id"));

        verify(categoryRepository, never()).deleteById(any());
        verifyNoInteractions(productRepository);
    }

    @Test
    void subcategoryWithProductsCannotBeDeletedAndNothingIsMutated() {
        stubCategory();
        when(productRepository.existsBySubCategoryIdIn(List.of("tennis-id"))).thenReturn(true);

        assertThrows(IllegalArgumentException.class,
                () -> categoryService.deleteSubCategory(category.getId(), "tennis-id"));

        assertOriginalCategoryUnchanged();
    }

    @Test
    void unusedSubcategoryCanBeDeletedFromImmutableList() {
        stubCategory();

        categoryService.deleteSubCategory(category.getId(), "tennis-id");

        assertEquals(List.of(new SubCategory("football-id", "Football")), category.getSubCategories());
        verify(productRepository).existsBySubCategoryIdIn(List.of("tennis-id"));
        verify(categoryRepository).save(category);
    }

    @Test
    void unknownSubcategoryCannotBeDeleted() {
        stubCategory();

        assertThrows(IllegalArgumentException.class,
                () -> categoryService.deleteSubCategory(category.getId(), "unknown-id"));

        assertOriginalCategoryUnchanged();
        verifyNoInteractions(productRepository);
    }

    @Test
    void individualSubcategoryRenameKeepsId() {
        stubCategory();

        SubCategoryDTO result = categoryService.updateSubCategory(category.getId(), "tennis-id",
                new SubCategoryRequest("tennis-id", "Racket sports"));

        assertEquals("tennis-id", result.getId());
        assertEquals("Racket sports", result.getName());
        verify(categoryRepository).save(category);
        verifyNoInteractions(productRepository);
    }

    @Test
    void individualRenameCannotDuplicateAnotherSubcategoryName() {
        stubCategory();

        assertThrows(IllegalArgumentException.class, () -> categoryService.updateSubCategory(category.getId(),
                "tennis-id", new SubCategoryRequest(" football ")));

        assertOriginalCategoryUnchanged();
    }

    @Test
    void individualRenameRejectsBodyIdThatDoesNotMatchPath() {
        stubCategory();

        assertThrows(IllegalArgumentException.class, () -> categoryService.updateSubCategory(category.getId(),
                "tennis-id", new SubCategoryRequest("football-id", "New name")));

        assertOriginalCategoryUnchanged();
    }

    @Test
    void newSubcategoryCanBeAddedToImmutableList() {
        stubCategory();

        SubCategoryDTO result = categoryService.createSubCategory(category.getId(), new SubCategoryRequest(" Basketball "));

        assertEquals("Basketball", result.getName());
        assertDoesNotThrow(() -> UUID.fromString(result.getId()));
        assertEquals(3, category.getSubCategories().size());
        verify(categoryRepository).save(category);
    }

    @Test
    void newSubcategoryCannotDuplicateExistingName() {
        stubCategory();

        assertThrows(IllegalArgumentException.class,
                () -> categoryService.createSubCategory(category.getId(), new SubCategoryRequest(" tennis ")));

        assertOriginalCategoryUnchanged();
    }

    @Test
    void createCategoryRejectsClientSuppliedSubcategoryIds() {
        assertThrows(IllegalArgumentException.class, () -> categoryService.createCategory(
                new CategoryRequest("New category", "Description", List.of(new SubCategoryRequest("foreign-id", "Tennis")))));

        verify(categoryRepository, never()).save(any());
        verifyNoInteractions(productRepository);
    }

    @Test
    void createCategoryWithoutSubcategoriesStoresEmptyList() {
        stubSave();

        CategoryDTO result = categoryService.createCategory(new CategoryRequest("New category", "Description", null));

        assertNotNull(result.getSubCategories());
        assertTrue(result.getSubCategories().isEmpty());
    }

    @Test
    void legacyCategoryWithNullListCanBeReadAndUpdated() {
        category.setSubCategories(null);
        stubCategory();
        stubSave();

        assertTrue(categoryService.getCategoryById(category.getId()).getSubCategories().isEmpty());
        CategoryDTO result = categoryService.updateCategory(category.getId(), updateRequest(List.of(new SubCategoryRequest("Tennis"))));

        assertEquals(1, result.getSubCategories().size());
        verifyNoInteractions(productRepository);
    }

    @Test
    void legacyCategoryWithNullListCanBeDeleted() {
        category.setSubCategories(null);
        stubCategory();

        categoryService.deleteCategory(category.getId());

        verify(categoryRepository).deleteById(category.getId());
        verifyNoInteractions(productRepository);
    }

    private void stubCategory() {
        when(categoryRepository.findById(category.getId())).thenReturn(Optional.of(category));
    }

    private void stubSave() {
        when(categoryRepository.save(any(Category.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private CategoryRequest updateRequest(List<SubCategoryRequest> subCategories) {
        return new CategoryRequest("Updated sports", "Updated description", subCategories);
    }

    private void assertOriginalCategoryUnchanged() {
        assertEquals("Sports", category.getName());
        assertEquals("Original description", category.getDescription());
        assertEquals(ORIGINAL_TIMESTAMP, category.getUpdatedAt());
        assertEquals(List.of(new SubCategory("tennis-id", "Tennis"), new SubCategory("football-id", "Football")),
                category.getSubCategories());
        verify(categoryRepository, never()).save(any());
    }
}
