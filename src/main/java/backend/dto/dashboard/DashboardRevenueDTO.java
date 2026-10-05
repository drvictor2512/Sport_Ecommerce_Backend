package backend.dto.dashboard;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/** Operational COD metrics, not accounting profit or carrier-settled funds. */
public record DashboardRevenueDTO(long completedOrderCount, BigDecimal itemsTotal, BigDecimal discountAmount,
                                  BigDecimal netItemsTotal, BigDecimal shippingFee, BigDecimal collectedTotal,
                                  @Schema(types = {"number", "null"}, description = "Tổng thu / số đơn hoàn tất, HALF_UP 2 số; null nếu không có đơn")
                                  BigDecimal averageOrderValue) {}
