package backend.dto.review;

import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;

public record HideReviewRequest(
        @NotNull @PositiveOrZero Long version,
        @NotBlank @Size(max = 500) @Schema(description = "Lý do vi phạm bắt buộc; lưu cùng actor ADMIN và thời điểm server.", example = "Nội dung spam") String reason) {}
