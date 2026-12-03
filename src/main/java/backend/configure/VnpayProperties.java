package backend.configure;

import backend.exception.PaymentGatewayException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;

/** Sandbox only. Missing configuration disables this feature without breaking COD. Never log this bean. */
@Component
public class VnpayProperties {
    public static final String SANDBOX_PAYMENT_URL = "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html";
    private final String merchant, secret, paymentUrl, returnUrl;
    private final int expirationMinutes;
    private final Duration expiryGrace;

    public VnpayProperties(@Value("${app.vnpay.tmn-code:}") String merchant,
                           @Value("${app.vnpay.hash-secret:}") String secret,
                           @Value("${app.vnpay.payment-url:}") String paymentUrl,
                           @Value("${app.vnpay.return-url:}") String returnUrl,
                           @Value("${app.vnpay.expiration-minutes:10}") int expirationMinutes,
                           @Value("${app.vnpay.expiry-grace-minutes:10}") int expiryGraceMinutes) {
        this.merchant = merchant.trim(); this.secret = secret; this.paymentUrl = paymentUrl.trim();
        this.returnUrl = returnUrl.trim(); this.expirationMinutes = expirationMinutes;
        // Used by the expiry job even when online checkout is disabled, so an invalid value fails at startup.
        if (expiryGraceMinutes < 0 || expiryGraceMinutes > 60)
            throw new IllegalArgumentException("VNPAY_EXPIRY_GRACE_MINUTES phải từ 0 đến 60");
        this.expiryGrace = Duration.ofMinutes(expiryGraceMinutes);
    }
    public void requireReady() {
        if (!merchant.matches("[A-Za-z0-9]{8}") || secret.isBlank() || !SANDBOX_PAYMENT_URL.equals(paymentUrl)
                || expirationMinutes < 5 || expirationMinutes > 30 || !validReturnUrl(returnUrl))
            throw new PaymentGatewayException("VNPay Sandbox chưa được cấu hình hợp lệ; hãy kiểm tra các biến VNPAY");
    }
    private static boolean validReturnUrl(String value) {
        try {
            URI uri = URI.create(value);
            boolean loopback = "localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost()) || "[::1]".equals(uri.getHost());
            return value.length() >= 10 && value.length() <= 255 && uri.getHost() != null
                    && ("https".equals(uri.getScheme()) || (loopback && "http".equals(uri.getScheme())))
                    && uri.getUserInfo() == null && uri.getFragment() == null && uri.getQuery() == null;
        } catch (IllegalArgumentException e) { return false; }
    }
    public String merchant() { return merchant; }
    public String secret() { return secret; }
    public String paymentUrl() { return paymentUrl; }
    public String returnUrl() { return returnUrl; }
    public int expirationMinutes() { return expirationMinutes; }
    /**
     * A customer can pay at the last second and VNPay's IPN arrives a little later. Unpaid orders are
     * released only after the link has been expired for this long, so a late success still marks the order paid.
     */
    public Instant releasableAt(Instant expiresAt) { return expiresAt.plus(expiryGrace); }
    /** Payments whose link expired at or before this instant may be released at {@code now}. */
    public Instant releaseCutoff(Instant now) { return now.minus(expiryGrace); }
}
