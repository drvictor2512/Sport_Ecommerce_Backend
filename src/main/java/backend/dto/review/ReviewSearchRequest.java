package backend.dto.review;

import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

@Data
public class ReviewSearchRequest {
    @Min(0) @Max(10000) private int page;
    @Min(1) @Max(100) private int size = 20;
    @Min(1) @Max(5) private Integer rating;
    public PageRequest pageable() {
        return PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
    }
}
