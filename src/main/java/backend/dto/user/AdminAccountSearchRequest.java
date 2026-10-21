package backend.dto.user;

import backend.model.UserEnum;
import backend.model.UserStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

@Data
@Schema(description = "Các bộ lọc kết hợp AND; keyword tìm chuỗi con trong tên hoặc email, không phân biệt hoa/thường")
public class AdminAccountSearchRequest {
    @Min(0) @Max(10000)
    @Schema(defaultValue = "0", description = "Trang bắt đầu từ 0")
    private int page = 0;

    @Min(1) @Max(100)
    @Schema(defaultValue = "20", description = "Số tài khoản mỗi trang, từ 1 đến 100")
    private int size = 20;

    @Size(max = 120)
    @Schema(description = "Tìm theo fullName hoặc email; coi ký tự regex là văn bản thường")
    private String keyword;

    private UserEnum role;
    private UserStatus status;

    @Schema(description = "Trạng thái khóa quản trị; bỏ trống để lấy cả khóa và chưa khóa")
    private Boolean locked;

    public Pageable toPageable() {
        if (page < 0 || page > 10000 || size < 1 || size > 100)
            throw new IllegalArgumentException("Thông số phân trang không hợp lệ");
        return PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
    }
}
