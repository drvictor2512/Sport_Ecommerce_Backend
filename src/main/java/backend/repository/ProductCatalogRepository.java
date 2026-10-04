package backend.repository;

import backend.model.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface ProductCatalogRepository {
    Page<Product> findProducts(ProductSearchFilter filter, Pageable pageable);
}
