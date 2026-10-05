package backend.dto.review;

import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;

public record UpdateReviewRequest(
        @NotNull @Min(1) @Max(5) Integer rating,
        @Size(max = 2000) @Schema(description = "Thay toàn bộ bình luận; bỏ qua/null/blank sẽ xóa về null. Văn bản thuần.") String comment,
        @NotNull @PositiveOrZero @Schema(description = "Version từ GET review của mình; stale trả 409, cần tải lại.") Long version) {}
