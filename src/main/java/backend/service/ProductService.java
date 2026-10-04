package backend.service;

import backend.dto.product.ProductDTO;
import backend.dto.product.ProductRequest;
import backend.exception.ResourceNotFoundException;
import backend.model.Category;
import backend.model.Product;
import backend.model.ProductStatus;
import backend.model.SubCategory;
import backend.repository.CategoryRepository;
import backend.repository.ProductRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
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

    public ProductDTO createProduct(ProductRequest request) {

        if (!subCategoryExists(request.getSubCategoryId())) {
            throw new IllegalArgumentException("Danh mục con không tồn tại");
        }
        var uploaded = mediaService.uploadImages(request.getImages());
        List<String> imageUrls = uploaded.stream().map(CloudinaryService.UploadedImage::url).toList();
        List<String> publicIds = uploaded.stream().map(CloudinaryService.UploadedImage::publicId).toList();

        Product product = Product.builder()
                .subCategoryId(request.getSubCategoryId())
                .name(request.getName())
                .description(request.getDescription())
                .brand(request.getBrand())
                .price(request.getPrice())
                .stockQuantity(request.getStockQuantity())
                .imageUrls(imageUrls)
                .imagePublicIds(publicIds)
                .status(request.getStatus())
                .createdAt(LocalDateTime.now(java.time.ZoneOffset.UTC))
                .updatedAt(LocalDateTime.now(java.time.ZoneOffset.UTC))
                .build();

        try {
            return convertToDTO(productRepository.save(product));
        } catch (RuntimeException e) {
            mediaService.queue(publicIds, "PRODUCT_SAVE_FAILED");
            throw e;
        }
    }


    /** Public catalog: the same visibility applies to anonymous, USER and ADMIN callers. */
    public List<ProductDTO> getAllProducts() {
        return productRepository.findByStatusInAndDeletedAtIsNull(PUBLIC_STATUSES)
                .stream()
                .map(this::convertToDTO)
                .toList();
    }


    public ProductDTO getProductById(String id) {
        Product product = productRepository.findByIdAndStatusInAndDeletedAtIsNull(id, PUBLIC_STATUSES)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm"));

        return convertToDTO(product);
    }



    public List<ProductDTO> searchProducts(String name) {
        return productRepository
                .findByNameContainingIgnoreCaseAndStatusInAndDeletedAtIsNull(name, PUBLIC_STATUSES)
                .stream()
                .map(this::convertToDTO)
                .toList();
    }

    /** Called only by the ADMIN-protected controller; no public visibility filter. */
    public List<ProductDTO> getAdminProducts() {
        return productRepository.findAll().stream().map(this::convertToDTO).toList();
    }

    public ProductDTO getAdminProductById(String id) {
        return productRepository.findById(id)
                .map(this::convertToDTO)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm"));
    }

    public ProductDTO updateProduct(String id, ProductRequest request) {
        Product product = productRepository.findById(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm"));

        if (!subCategoryExists(request.getSubCategoryId())) {
            throw new IllegalArgumentException("Danh mục con không tồn tại");
        }

        product.setSubCategoryId(request.getSubCategoryId());
        product.setName(request.getName());
        product.setDescription(request.getDescription());
        product.setBrand(request.getBrand());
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
        try { savedProduct = productRepository.save(product); }
        catch (RuntimeException e) {
            if (!newPublicIds.isEmpty()) mediaService.queue(newPublicIds, "PRODUCT_SAVE_FAILED");
            throw e;
        }
        if (!newPublicIds.isEmpty() && oldPublicIds != null && !oldPublicIds.isEmpty()) mediaService.queue(oldPublicIds, "PRODUCT_IMAGES_REPLACED");
        return convertToDTO(savedProduct);
    }


    public void deleteProduct(String id) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm"));
        productRepository.delete(product);
        if (product.getImagePublicIds() != null && !product.getImagePublicIds().isEmpty())
            mediaService.queue(product.getImagePublicIds(), "PRODUCT_DELETED");
    }
    public List<ProductDTO> getProductsBySubCategory(String subCategoryId) {
        if (subCategoryId == null || subCategoryId.isBlank()) {
            throw new IllegalArgumentException("ID danh mục con không được để trống");
        }
        if (!subCategoryExists(subCategoryId)) {
            throw new ResourceNotFoundException("Danh mục con không tồn tại");
        }

        return productRepository
                .findBySubCategoryIdAndStatusInAndDeletedAtIsNull(subCategoryId, PUBLIC_STATUSES)
                .stream()
                .map(this::convertToDTO)
                .toList();
    }
    public List<ProductDTO> getProductsByCategory(String categoryId) {

        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy danh mục"));

        if (category.getSubCategories() == null) {
            return List.of();
        }
        List<Product> products = new ArrayList<>();
        for (SubCategory subCategory : category.getSubCategories()) {
            List<Product> subCategoryProducts = productRepository.findBySubCategoryIdAndStatusInAndDeletedAtIsNull(subCategory.getId(), PUBLIC_STATUSES);
            products.addAll(subCategoryProducts);
        }
        return products.stream()
                .map(this::convertToDTO)
                .toList();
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
}
