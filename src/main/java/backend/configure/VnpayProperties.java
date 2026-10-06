package backend.configure;

import backend.exception.PaymentGatewayException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.net.URI;

/** Sandbox only. Missing configuration disables this feature without breaking COD. Never log this bean. */
@Component
public class VnpayProperties {
    public static final String SANDBOX_PAYMENT_URL = "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html";
    public static final String SANDBOX_QUERY_URL = "https://sandbox.vnpayment.vn/merchant_webapi/api/transaction";
    private final String merchant, secret, paymentUrl, returnUrl, queryIp;
    private final int expirationMinutes;

    public VnpayProperties(@Value("${app.vnpay.tmn-code:}") String merchant,
                           @Value("${app.vnpay.hash-secret:}") String secret,
                           @Value("${app.vnpay.payment-url:}") String paymentUrl,
                           @Value("${app.vnpay.return-url:}") String returnUrl,
                           @Value("${app.vnpay.expiration-minutes:15}") int expirationMinutes,
                           @Value("${app.vnpay.query-ip:}") String queryIp) {
        this.merchant = merchant.trim(); this.secret = secret; this.paymentUrl = paymentUrl.trim();
        this.returnUrl = returnUrl.trim(); this.expirationMinutes = expirationMinutes; this.queryIp = queryIp.trim();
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
    public String queryIp() { return queryIp; }
}
