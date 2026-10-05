package backend.dto.order;

import backend.model.ShippingRecipient;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public record CheckoutRequest(
        @NotNull @Min(0) @Schema(description = "cartVersion từ GET /api/cart; checkout toàn bộ giỏ ở phiên bản này") Long cartVersion,
        @NotNull @Valid ShippingRecipient recipient,
        @Size(max = 100) @Schema(description = "Tùy chọn, một coupon cho tiền hàng; không giảm phí ship") String couponCode) {}
