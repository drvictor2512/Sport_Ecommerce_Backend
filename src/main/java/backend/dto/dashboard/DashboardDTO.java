package backend.dto.dashboard;

import backend.model.OrderStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public record DashboardDTO(LocalDate from, LocalDate toExclusive, String timeZone, String currency,
                           Instant generatedAt, long createdOrderCount,
                           Map<OrderStatus, Long> createdOrdersByCurrentStatus,
                           DashboardRevenueDTO revenue, List<DashboardDailyDTO> daily) {}
