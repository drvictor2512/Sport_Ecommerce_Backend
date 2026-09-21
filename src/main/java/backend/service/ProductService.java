package backend.service;

import backend.dto.product.ProductDTO;
import backend.dto.product.ProductRequest;
import backend.model.Category;
import backend.model.Product;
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

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private CloudinaryService cloudinaryService;

    public ProductDTO createProduct(ProductRequest request) {

        if (!subCategoryExists(request.getSubCategoryId())) {
            throw new IllegalArgumentException("Danh mục con không tồn tại");
        }
        List<String> imageUrls = request.getImages()
                .stream()
                .map(cloudinaryService::uploadImage)
                .toList();

        Product product = Product.builder()
                .subCategoryId(request.getSubCategoryId())
                .name(request.getName())
                .description(request.getDescription())
                .brand(request.getBrand())
                .price(request.getPrice())
                .stockQuantity(request.getStockQuantity())
                .imageUrls(imageUrls)
                .status(request.getStatus())
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();

        Product savedProduct = productRepository.save(product);
        return convertToDTO(savedProduct);
    }


    public List<ProductDTO> getAllProducts() {
        return productRepository.findAll()
                .stream()
                .map(this::convertToDTO)
                .toList();
    }


    public ProductDTO getProductById(String id) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy sản phẩm"));

        return convertToDTO(product);
    }



    public List<ProductDTO> searchProducts(String name) {
        return productRepository
                .findByNameContainingIgnoreCase(name)
                .stream()
                .map(this::convertToDTO)
                .toList();
    }

    public ProductDTO updateProduct(String id, ProductRequest request) {
        Product product = productRepository.findById(id)
                        .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy sản phẩm"));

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

        // Nếu có ảnh mới thì upload
        if (request.getImages() != null && !request.getImages().isEmpty()) {
            List<String> imageUrls = request.getImages()
                    .stream()
                    .map(cloudinaryService::uploadImage)
                    .toList();
            product.setImageUrls(imageUrls);
        }
        product.setUpdatedAt(LocalDateTime.now());
        Product savedProduct = productRepository.save(product);
        return convertToDTO(savedProduct);
    }


    public void deleteProduct(String id) {
        if (!productRepository.existsById(id)) {
            throw new IllegalArgumentException("Không tìm thấy sản phẩm");
        }

        productRepository.deleteById(id);
    }
    public List<ProductDTO> getProductsBySubCategory(String subCategoryId) {
        if (!subCategoryExists(subCategoryId)) {
            throw new IllegalArgumentException("Danh mục con không tồn tại");
        }

        return productRepository
                .findBySubCategoryId(subCategoryId)
                .stream()
                .map(this::convertToDTO)
                .toList();
    }
    public List<ProductDTO> getProductsByCategory(String categoryId) {

        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy danh mục"));

        if (category.getSubCategories() == null) {
            return List.of();
        }
        List<Product> products = new ArrayList<>();
        for (SubCategory subCategory : category.getSubCategories()) {
            List<Product> subCategoryProducts = productRepository.findBySubCategoryId(subCategory.getId());
            products.addAll(subCategoryProducts);
        }
        return products.stream()
                .map(this::convertToDTO)
                .toList();
    }

    private boolean subCategoryExists(String subCategoryId) {

        return categoryRepository.findAll()
                .stream()
                .anyMatch(category -> category.getSubCategories()
                                .stream()
                                .anyMatch(subCategory -> subCategory.getId().equals(subCategoryId))
                );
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
                .createdAt(product.getCreatedAt())
                .updatedAt(product.getUpdatedAt())
                .build();
    }
}