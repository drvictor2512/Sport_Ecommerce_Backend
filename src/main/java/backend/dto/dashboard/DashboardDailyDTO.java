package backend.dto.dashboard;

import java.time.LocalDate;

public record DashboardDailyDTO(LocalDate date, long createdOrderCount, DashboardRevenueDTO revenue) {}
