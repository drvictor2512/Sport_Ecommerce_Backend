package backend.dto.dashboard;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

@Data
public class DashboardRequest {
    @Schema(description = "true lấy toàn bộ lịch sử; không gửi cùng from/to")
    private boolean allTime;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    @Schema(description = "Ngày bắt đầu UTC, inclusive. Cần gửi cùng to; bỏ cả hai dùng 30 ngày gồm hôm nay UTC", example = "2026-10-01")
    private LocalDate from;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    @Schema(description = "Ngày kết thúc UTC, exclusive. Khoảng 1–366 ngày, năm 1–9999; cho phép ngày tương lai", example = "2026-10-06")
    private LocalDate to;

    @AssertTrue(message = "allTime=true không gửi cùng from/to; nếu chọn khoảng ngày, from/to phải cùng có, năm 1–9999 và khoảng [from,to) từ 1–366 ngày")
    @JsonIgnore @Schema(hidden = true)
    public boolean isRangeValid() {
        if (allTime) return from == null && to == null;
        if (from == null || to == null) return from == null && to == null;
        long days = ChronoUnit.DAYS.between(from, to);
        return from.getYear() >= 1 && to.getYear() <= 9999 && days >= 1 && days <= 366;
    }
}
