package backend.dto.review;

import jakarta.validation.constraints.*;

public record UnhideReviewRequest(@NotNull @PositiveOrZero Long version, @NotBlank @Size(max = 500) String reason) {}
