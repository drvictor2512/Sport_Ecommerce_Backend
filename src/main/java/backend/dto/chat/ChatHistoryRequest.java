package backend.dto.chat;

import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

@Data
public class ChatHistoryRequest {
    @Min(0) @Max(10000)
    private int page = 0;
    @Min(1) @Max(100)
    private int size = 20;

    public Pageable toPageable() {
        if (page < 0 || page > 10000 || size < 1 || size > 100)
            throw new IllegalArgumentException("Thông số phân trang không hợp lệ");
        return PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    }
}
