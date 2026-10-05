package backend.dto.order;

import backend.model.OrderStatus;
import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

@Data
public class OrderSearchRequest {
    @Min(0) @Max(10000) private int page;
    @Min(1) @Max(100) private int size = 20;
    private OrderStatus status;
    public PageRequest pageable() { return PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"))); }
}
