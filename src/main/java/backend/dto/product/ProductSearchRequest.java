package backend.dto.product;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.util.Set;

@Data
public class ProductSearchRequest {
    private static final Set<String> SORT_FIELDS = Set.of("name", "price", "createdAt", "updatedAt", "stockQuantity");
    @Min(value = 0, message = "page phải >= 0")
    @Max(value = 10000, message = "page tối đa là 10000")
    private int page = 0;
    @Min(value = 1, message = "size phải >= 1")
    @Max(value = 100, message = "size tối đa là 100")
    private int size = 20;
    @Size(max = 120, message = "Tên tìm kiếm tối đa 120 ký tự")
    private String name;
    @Size(max = 80, message = "Hãng tối đa 80 ký tự")
    private String brand;
    @Size(min = 1, max = 100, message = "categoryId phải từ 1 đến 100 ký tự")
    @Pattern(regexp = "(?s).*\\S.*", message = "categoryId không được trống")
    private String categoryId;
    @Size(min = 1, max = 100, message = "subCategoryId phải từ 1 đến 100 ký tự")
    @Pattern(regexp = "(?s).*\\S.*", message = "subCategoryId không được trống")
    private String subCategoryId;
    @PositiveOrZero(message = "minPrice không được âm")
    @Digits(integer = 15, fraction = 4, message = "minPrice tối đa 15 chữ số nguyên và 4 chữ số thập phân")
    private BigDecimal minPrice;
    @PositiveOrZero(message = "maxPrice không được âm")
    @Digits(integer = 15, fraction = 4, message = "maxPrice tối đa 15 chữ số nguyên và 4 chữ số thập phân")
    private BigDecimal maxPrice;
    @NotBlank(message = "sortBy không được trống")
    @Pattern(regexp = "name|price|createdAt|updatedAt|stockQuantity", message = "Trường sort không được hỗ trợ")
    private String sortBy = "createdAt";
    @NotBlank(message = "direction không được trống")
    @Pattern(regexp = "(?i)asc|desc", message = "direction chỉ được asc hoặc desc")
    private String direction = "desc";

    @AssertTrue(message = "minPrice không được lớn hơn maxPrice")
    @JsonIgnore
    public boolean isPriceRangeValid() {
        return minPrice == null || maxPrice == null || minPrice.compareTo(maxPrice) <= 0;
    }

    public Pageable toPageable() {
        if (page < 0 || page > 10000 || size < 1 || size > 100 || !SORT_FIELDS.contains(sortBy == null ? "" : sortBy))
            throw new IllegalArgumentException("Thông số phân trang hoặc sort không hợp lệ");
        if (direction == null || !(direction.equalsIgnoreCase("asc") || direction.equalsIgnoreCase("desc")))
            throw new IllegalArgumentException("direction chỉ được asc hoặc desc");
        if (!isPriceRangeValid()) throw new IllegalArgumentException("minPrice không được lớn hơn maxPrice");
        // Always break ties with Mongo _id (mapped from the entity's id), independent of direction.
        return PageRequest.of(page, size, Sort.by(new Sort.Order(Sort.Direction.fromString(direction), sortBy), Sort.Order.asc("id")));
    }
}
