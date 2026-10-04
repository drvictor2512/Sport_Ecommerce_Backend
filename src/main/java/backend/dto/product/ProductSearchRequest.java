package backend.dto.product;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.util.Set;

@Data
@Schema(description = "Filter kết hợp AND. Giá min/max bao gồm hai mốc; tên tìm chuỗi con, hãng khớp chính xác, không phân biệt hoa/thường. Sort luôn thêm ID tăng dần để ổn định khi bằng nhau.")
public class ProductSearchRequest {
    private static final Set<String> SORT_FIELDS = Set.of("name", "price", "createdAt", "updatedAt", "stockQuantity");
    @Min(value = 0, message = "page phải >= 0")
    @Max(value = 10000, message = "page tối đa là 10000")
    @Schema(description = "Trang bắt đầu từ 0", defaultValue = "0", example = "0")
    private int page = 0;
    @Min(value = 1, message = "size phải >= 1")
    @Max(value = 100, message = "size tối đa là 100")
    @Schema(description = "Số sản phẩm mỗi trang (1–100)", defaultValue = "20", example = "20")
    private int size = 20;
    @Size(max = 120, message = "Tên tìm kiếm tối đa 120 ký tự")
    @Schema(description = "Tên chứa chuỗi tìm kiếm, không thực thi regex", example = "bóng")
    private String name;
    @Size(max = 80, message = "Hãng tối đa 80 ký tự")
    @Schema(description = "Hãng khớp chính xác, không phân biệt hoa/thường", example = "Nike")
    private String brand;
    @Size(min = 1, max = 100, message = "categoryId phải từ 1 đến 100 ký tự")
    @Pattern(regexp = "(?s).*\\S.*", message = "categoryId không được trống")
    @Schema(description = "ID danh mục cha; kết hợp với subCategoryId phải cùng danh mục")
    private String categoryId;
    @Size(min = 1, max = 100, message = "subCategoryId phải từ 1 đến 100 ký tự")
    @Pattern(regexp = "(?s).*\\S.*", message = "subCategoryId không được trống")
    @Schema(description = "ID danh mục con (UUID từ response category)")
    private String subCategoryId;
    @PositiveOrZero(message = "minPrice không được âm")
    @Digits(integer = 15, fraction = 4, message = "minPrice tối đa 15 chữ số nguyên và 4 chữ số thập phân")
    @Schema(description = "Giá tối thiểu, không lớn hơn maxPrice", example = "100000")
    private BigDecimal minPrice;
    @PositiveOrZero(message = "maxPrice không được âm")
    @Digits(integer = 15, fraction = 4, message = "maxPrice tối đa 15 chữ số nguyên và 4 chữ số thập phân")
    @Schema(description = "Giá tối đa", example = "1000000")
    private BigDecimal maxPrice;
    @NotBlank(message = "sortBy không được trống")
    @Pattern(regexp = "name|price|createdAt|updatedAt|stockQuantity", message = "Trường sort không được hỗ trợ")
    @Schema(defaultValue = "createdAt", allowableValues = {"name", "price", "createdAt", "updatedAt", "stockQuantity"})
    private String sortBy = "createdAt";
    @NotBlank(message = "direction không được trống")
    @Pattern(regexp = "(?i)asc|desc", message = "direction chỉ được asc hoặc desc")
    @Schema(defaultValue = "desc", allowableValues = {"asc", "desc"})
    private String direction = "desc";

    @AssertTrue(message = "minPrice không được lớn hơn maxPrice")
    @JsonIgnore
    @Schema(hidden = true)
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
