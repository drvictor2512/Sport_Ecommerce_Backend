package backend.dto.review;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.Map;

public record ReviewSummaryDTO(long reviewCount,
        @Schema(types = {"number", "null"}, description = "Trung bình làm tròn HALF_UP 2 chữ số; null khi chưa có review hiển thị.") BigDecimal averageRating,
        @Schema(description = "Số review theo từng mức sao 1–5, gồm cả mức có số lượng 0.") Map<Integer, Long> ratingCounts) {}
