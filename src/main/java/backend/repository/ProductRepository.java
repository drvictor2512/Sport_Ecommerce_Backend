package backend.repository;

import backend.model.Product;
import backend.model.ProductStatus;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ProductRepository extends MongoRepository<Product, String>, ProductCatalogRepository {
    // Apply visibility in Mongo, not after fetching unrestricted catalog data.
    List<Product> findByStatusInAndDeletedAtIsNull(Collection<ProductStatus> statuses);

    Optional<Product> findByIdAndStatusInAndDeletedAtIsNull(String id, Collection<ProductStatus> statuses);

    List<Product> findBySubCategoryIdAndStatusInAndDeletedAtIsNull(String subCategoryId, Collection<ProductStatus> statuses);

    List<Product> findByNameContainingIgnoreCaseAndStatusInAndDeletedAtIsNull(String name, Collection<ProductStatus> statuses);

    List<Product> findBySubCategoryId(String subCategoryId);

    boolean existsBySubCategoryIdIn(Collection<String> subCategoryIds);

    List<Product> findByNameContainingIgnoreCase(String name);

    List<Product> findByBrandContainingIgnoreCase(String brand);
}
