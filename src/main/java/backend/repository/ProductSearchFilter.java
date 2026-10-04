package backend.repository;

import backend.model.ProductStatus;
import java.math.BigDecimal;
import java.util.List;

/** Resolved service-level filter; null lists mean unrestricted, empty subcategory list means no matches. */
public record ProductSearchFilter(String name, String brand, List<String> subCategoryIds,
                                  BigDecimal minPrice, BigDecimal maxPrice,
                                  List<ProductStatus> statuses, boolean includeDeleted) {
    public ProductSearchFilter {
        subCategoryIds = subCategoryIds == null ? null : List.copyOf(subCategoryIds);
        statuses = statuses == null ? null : List.copyOf(statuses);
    }
}
