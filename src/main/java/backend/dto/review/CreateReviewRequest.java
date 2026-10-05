package backend.dto.review;

import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;

public record CreateReviewRequest(
        @NotNull @Min(1) @Max(5) @Schema(example = "5") Integer rating,
        @Size(max = 2000) @Schema(description = "Bình luận văn bản thuần, tùy chọn; trim, blank thành null. Không phải HTML.") String comment) {}
