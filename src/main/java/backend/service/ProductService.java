package backend.service;

import backend.dto.product.ProductDTO;
import backend.dto.product.ProductRequest;
import backend.dto.product.ProductSearchRequest;
import backend.dto.product.AdminProductSearchRequest;
import backend.dto.product.ProductLifecycleAuditDTO;
import backend.dto.common.PageResponse;
import backend.exception.ResourceNotFoundException;
import backend.exception.ResourceConflictException;
import backend.model.Category;
import backend.model.Product;
import backend.model.ProductStatus;
import backend.model.SubCategory;
import backend.repository.CategoryRepository;
import backend.repository.ProductRepository;
import backend.repository.ProductSearchFilter;
import org.springframework.data.domain.Page;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.security.authentication.BadCredentialsException;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class ProductService {
    // Stock does not control visibility: sold-out products remain in the public catalog.
    private static final List<ProductStatus> PUBLIC_STATUSES = List.of(ProductStatus.ACTIVE, ProductStatus.OUT_OF_STOCK);

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private MediaService mediaService;

    @Autowired
    private CatalogReferenceWrites referenceWrites;

    public ProductDTO createProduct(ProductRequest request) {

        String subCategoryId = trimToNull(request.getSubCategoryId());
        if (!subCategoryExists(subCategoryId)) {
            throw new IllegalArgumentException("Danh mục con không tồn tại");
        }
        var uploaded = mediaService.uploadImages(request.getImages());
        List<String> imageUrls = uploaded.stream().map(CloudinaryService.UploadedImage::url).toList();
        List<String> publicIds = uploaded.stream().map(CloudinaryService.UploadedImage::publicId).toList();

        Product product = Product.builder()
                .subCategoryId(subCategoryId)
                .name(request.getName().trim())
                .description(request.getDescription())
                .brand(trimToNull(request.getBrand()))
                .price(request.getPrice())
                .stockQuantity(request.getStockQuantity())
                .imageUrls(imageUrls)
                .imagePublicIds(publicIds)
                .status(request.getStatus())
                .createdAt(LocalDateTime.now(java.time.ZoneOffset.UTC))
                .updatedAt(LocalDateTime.now(java.time.ZoneOffset.UTC))
                .build();

        try {
            return convertToDTO(referenceWrites.saveProduct(product, false));
        } catch (RuntimeException e) {
            if (definitelyFailed(e)) mediaService.queue(publicIds, "PRODUCT_SAVE_FAILED");
            throw e;
        }
    }


    /** Public catalog: the same visibility applies to anonymous, USER and ADMIN callers. */
    public PageResponse<ProductDTO> getAllProducts(ProductSearchRequest request) {
        return PageResponse.from(search(request, PUBLIC_STATUSES, false).map(this::convertToDTO));
    }


    public ProductDTO getProductById(String id) {
        Product product = productRepository.findByIdAndStatusInAndDeletedAtIsNull(id, PUBLIC_STATUSES)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm"));

        return convertToDTO(product);
    }



    public PageResponse<ProductDTO> searchProducts(ProductSearchRequest request) {
        if (trimToNull(request.getName()) == null) throw new IllegalArgumentException("Tên tìm kiếm không được trống");
        return getAllProducts(request);
    }

    /** Called only by the ADMIN-protected controller; no public visibility filter. */
    public PageResponse<ProductDTO> getAdminProducts(AdminProductSearchRequest request) {
        return PageResponse.from(search(request, request.getStatus() == null ? null : List.of(request.getStatus()),
                request.isIncludeDeleted()).map(this::convertToAdminDTO));
    }

    public ProductDTO getAdminProductById(String id) {
        return productRepository.findById(id)
                .map(this::convertToAdminDTO)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm"));
    }

    public ProductDTO updateProduct(String id, ProductRequest request) {
        Product product = productRepository.findById(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm"));

        if (product.getDeletedAt() != null) {
            throw new ResourceConflictException("Sản phẩm đã xóa; cần khôi phục trước khi cập nhật");
        }
        String subCategoryId = trimToNull(request.getSubCategoryId());
        if (!subCategoryExists(subCategoryId)) {
            throw new IllegalArgumentException("Danh mục con không tồn tại");
        }

        product.setSubCategoryId(subCategoryId);
        product.setName(request.getName().trim());
        product.setDescription(request.getDescription());
        product.setBrand(trimToNull(request.getBrand()));
        product.setPrice(request.getPrice());
        product.setStockQuantity(request.getStockQuantity());
        product.setStatus(request.getStatus());

        List<String> oldPublicIds = product.getImagePublicIds();
        List<String> newPublicIds = List.of();
        if (request.getImages() != null && !request.getImages().isEmpty()) {
            var uploaded = mediaService.uploadImages(request.getImages());
            newPublicIds = uploaded.stream().map(CloudinaryService.UploadedImage::publicId).toList();
            product.setImageUrls(uploaded.stream().map(CloudinaryService.UploadedImage::url).toList());
            product.setImagePublicIds(newPublicIds);
        }
        product.setUpdatedAt(LocalDateTime.now(java.time.ZoneOffset.UTC));
        Product savedProduct;
        try { savedProduct = referenceWrites.saveProduct(product, false); }
        catch (RuntimeException e) {
            if (!newPublicIds.isEmpty() && definitelyFailed(e)) mediaService.queue(newPublicIds, "PRODUCT_SAVE_FAILED");
            throw e;
        }
        if (!newPublicIds.isEmpty() && oldPublicIds != null && !oldPublicIds.isEmpty()) mediaService.queue(oldPublicIds, "PRODUCT_IMAGES_REPLACED");
        return convertToDTO(savedProduct);
    }


    public void deleteProduct(String id, String actorId) {
        requireActor(actorId);
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm"));
        if (product.getDeletedAt() != null) return;
        LocalDateTime now = LocalDateTime.now(java.time.ZoneOffset.UTC);
        product.setDeletedAt(now);
        product.setLastDeletedAt(now);
        product.setLastDeletedBy(actorId);
        product.setUpdatedAt(now);
        // @Version protects this read-modify-save against concurrent update/delete/restore.
        // Do not delete the document or queue its images: restore must retain them.
        productRepository.save(product);
    }

    public ProductDTO restoreProduct(String id, String actorId) {
        requireActor(actorId);
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm"));
        if (product.getDeletedAt() == null) {
            throw new ResourceConflictException("Sản phẩm chưa bị xóa; không thể khôi phục");
        }
        if (!subCategoryExists(product.getSubCategoryId())) {
            throw new ResourceConflictException("Danh mục con của sản phẩm không còn tồn tại; cần xử lý dữ liệu trước khi khôi phục");
        }
        LocalDateTime now = LocalDateTime.now(java.time.ZoneOffset.UTC);
        // Preserve a known legacy deletion time, but never invent the historical actor.
        if (product.getLastDeletedAt() == null) product.setLastDeletedAt(product.getDeletedAt());
        product.setDeletedAt(null);
        product.setStatus(ProductStatus.INACTIVE);
        product.setLastRestoredAt(now);
        product.setLastRestoredBy(actorId);
        product.setUpdatedAt(now);
        return convertToAdminDTO(referenceWrites.saveProduct(product, true));
    }

    private boolean definitelyFailed(RuntimeException e) {
        // An unresolved commit/network error may have persisted these images. Do not schedule deletion.
        return !(e instanceof org.springframework.dao.DataAccessException)
                || e instanceof org.springframework.dao.OptimisticLockingFailureException
                || e instanceof org.springframework.dao.DuplicateKeyException;
    }

    private void requireActor(String actorId) {
        if (actorId == null || actorId.isBlank()) {
            throw new BadCredentialsException("Không xác định được người thao tác");
        }
    }
    public PageResponse<ProductDTO> getProductsBySubCategory(String subCategoryId, ProductSearchRequest request) {
        requireMatchingPath(subCategoryId, request.getSubCategoryId());
        request.setSubCategoryId(subCategoryId);
        return getAllProducts(request);
    }
    public PageResponse<ProductDTO> getProductsByCategory(String categoryId, ProductSearchRequest request) {
        requireMatchingPath(categoryId, request.getCategoryId());
        request.setCategoryId(categoryId);
        return getAllProducts(request);
    }

    private Page<Product> search(ProductSearchRequest request, List<ProductStatus> statuses, boolean includeDeleted) {
        var pageable = request.toPageable();
        String categoryId = trimToNull(request.getCategoryId()), subId = trimToNull(request.getSubCategoryId());
        List<String> subIds = null;
        if (categoryId != null) {
            Category category = categoryRepository.findById(categoryId)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy danh mục"));
            subIds = category.getSubCategories() == null ? List.of() : category.getSubCategories().stream()
                    .map(SubCategory::getId).filter(id -> id != null && !id.isBlank()).distinct().toList();
            if (subId != null) {
                if (!subIds.contains(subId)) throw new IllegalArgumentException("Danh mục con không thuộc danh mục đã chọn");
                subIds = List.of(subId);
            }
        } else if (subId != null) {
            if (!subCategoryExists(subId)) throw new ResourceNotFoundException("Danh mục con không tồn tại");
            subIds = List.of(subId);
        }
        if (subIds != null && subIds.isEmpty()) return Page.empty(pageable);
        var filter = new ProductSearchFilter(trimToNull(request.getName()), trimToNull(request.getBrand()), subIds,
                request.getMinPrice(), request.getMaxPrice(), statuses, includeDeleted);
        return productRepository.findProducts(filter, pageable);
    }

    private void requireMatchingPath(String pathId, String queryId) {
        if (pathId == null || pathId.isBlank()) throw new IllegalArgumentException("ID danh mục không được trống");
        if (queryId != null && !pathId.equals(trimToNull(queryId)))
            throw new IllegalArgumentException("ID trong query không khớp đường dẫn");
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private boolean subCategoryExists(String subCategoryId) {
        return subCategoryId != null && !subCategoryId.isBlank()
                && categoryRepository.existsBySubCategories_Id(subCategoryId);
    }
    private ProductDTO convertToDTO(Product product) {

        return ProductDTO.builder()
                .id(product.getId())
                .subCategoryId(product.getSubCategoryId())
                .name(product.getName())
                .description(product.getDescription())
                .brand(product.getBrand())
                .price(product.getPrice())
                .stockQuantity(product.getStockQuantity())
                .imageUrls(product.getImageUrls())
                .status(product.getStatus())
                .deletedAt(product.getDeletedAt())
                .createdAt(product.getCreatedAt())
                .updatedAt(product.getUpdatedAt())
                .build();
    }

    private ProductDTO convertToAdminDTO(Product product) {
        ProductDTO dto = convertToDTO(product);
        if (product.getLastDeletedAt() != null || product.getLastDeletedBy() != null
                || product.getLastRestoredAt() != null || product.getLastRestoredBy() != null) {
            dto.setLifecycleAudit(new ProductLifecycleAuditDTO(product.getLastDeletedAt(), product.getLastDeletedBy(),
                    product.getLastRestoredAt(), product.getLastRestoredBy()));
        }
        return dto;
    }
}
