package backend.service;

import backend.configure.VnpayProperties;
import backend.exception.PaymentGatewayException;
import backend.model.Payment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.stream.Collectors;

@Component
public class VnpayGateway {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuuMMddHHmmss")
            .withResolverStyle(ResolverStyle.STRICT).withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private static final List<String> QUERY_RESPONSE_FIELDS = List.of("vnp_ResponseId", "vnp_Command", "vnp_ResponseCode",
            "vnp_Message", "vnp_TmnCode", "vnp_TxnRef", "vnp_Amount", "vnp_BankCode", "vnp_PayDate",
            "vnp_TransactionNo", "vnp_TransactionType", "vnp_TransactionStatus", "vnp_OrderInfo",
            "vnp_PromotionCode", "vnp_PromotionAmount");
    private final VnpayProperties config;
    private final RestTemplate http;
    private final Clock clock;
    @Autowired
    public VnpayGateway(VnpayProperties config, Clock clock,
                        @Value("${app.external.connect-timeout-ms:3000}") int connectMs,
                        @Value("${app.external.read-timeout-ms:10000}") int readMs) {
        this(config, clock, ResendService.timedRestTemplate(connectMs, readMs));
    }
    VnpayGateway(VnpayProperties config, Clock clock, RestTemplate http) {
        this.config = config; this.clock = clock; this.http = http;
    }
    public void requireReady() { config.requireReady(); }
    public String merchant() { return config.merchant(); }
    public Instant expiresAt(Instant created) { return created.plusSeconds(config.expirationMinutes() * 60L); }
    public static String providerAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 0)
            throw new IllegalArgumentException("VNPay yêu cầu tổng tiền VND nguyên dương");
        String units = amount.multiply(BigDecimal.valueOf(100)).toBigIntegerExact().toString();
        if (units.length() > 12) throw new IllegalArgumentException("Tổng tiền vượt giới hạn 12 chữ số của VNPay sau khi nhân 100");
        return units;
    }
    public String paymentUrl(Payment payment, String clientIp) {
        requireReady(); requireIp(clientIp);
        Map<String, String> fields = new TreeMap<>();
        fields.put("vnp_Version", "2.1.0"); fields.put("vnp_Command", "pay");
        fields.put("vnp_TmnCode", payment.getMerchant()); fields.put("vnp_Amount", providerAmount(payment.getAmount()));
        fields.put("vnp_CurrCode", "VND"); fields.put("vnp_TxnRef", payment.getId());
        fields.put("vnp_OrderInfo", "Thanh toan don hang " + payment.getOrderId());
        fields.put("vnp_OrderType", "other"); fields.put("vnp_Locale", "vn");
        fields.put("vnp_ReturnUrl", config.returnUrl()); fields.put("vnp_IpAddr", clientIp);
        fields.put("vnp_CreateDate", DATE.format(payment.getCreatedAt())); fields.put("vnp_ExpireDate", DATE.format(payment.getExpiresAt()));
        String query = canonical(fields);
        return config.paymentUrl() + "?" + query + "&vnp_SecureHash=" + hmac(config.secret(), query);
    }
    /** Reject duplicated parameters rather than silently selecting first/last values. */
    public Map<String, String> verifiedCallback(MultiValueMap<String, String> parameters) {
        requireReady();
        if (parameters == null || parameters.size() > 30) throw new IllegalArgumentException("Callback VNPay không hợp lệ");
        Map<String, String> fields = new TreeMap<>();
        for (var e : parameters.entrySet()) {
            if (!e.getKey().matches("vnp_[A-Za-z0-9_]{1,40}") || e.getValue() == null || e.getValue().size() != 1
                    || e.getValue().getFirst() == null || e.getValue().getFirst().length() > 1024)
                throw new IllegalArgumentException("Callback VNPay không hợp lệ");
            fields.put(e.getKey(), e.getValue().getFirst());
        }
        String supplied = fields.remove("vnp_SecureHash"); fields.remove("vnp_SecureHashType");
        if (!matchesHash(supplied, hmac(config.secret(), canonical(fields))))
            throw new IllegalArgumentException("Chữ ký VNPay không hợp lệ");
        if (!config.merchant().equals(fields.get("vnp_TmnCode"))) throw new IllegalArgumentException("Merchant VNPay không hợp lệ");
        requireResultFields(fields);
        return Collections.unmodifiableMap(fields);
    }
    private static void requireResultFields(Map<String, String> fields) {
        if (!value(fields, "vnp_TxnRef").matches("VP[0-9a-f]{64}")
                || !value(fields, "vnp_Amount").matches("[0-9]{1,12}")
                || !value(fields, "vnp_ResponseCode").matches("[0-9]{2}")
                || !value(fields, "vnp_TransactionStatus").matches("[0-9]{2}"))
            throw new IllegalArgumentException("Callback VNPay thiếu hoặc sai dữ liệu");
        if (fields.containsKey("vnp_CurrCode") && !"VND".equals(fields.get("vnp_CurrCode")))
            throw new IllegalArgumentException("Sai tiền tệ VNPay"); // Pay IPN normally omits currency.
    }
    public Map<String, String> query(Payment payment) {
        requireReady(); requireIp(config.queryIp());
        if (!merchant().equals(payment.getMerchant())) throw new PaymentGatewayException("Merchant của payment không khớp cấu hình hiện tại");
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("vnp_RequestId", UUID.randomUUID().toString().replace("-", ""));
        fields.put("vnp_Version", "2.1.0"); fields.put("vnp_Command", "querydr");
        fields.put("vnp_TmnCode", merchant()); fields.put("vnp_TxnRef", payment.getId());
        fields.put("vnp_TransactionDate", DATE.format(payment.getCreatedAt()));
        fields.put("vnp_CreateDate", DATE.format(clock.instant())); fields.put("vnp_IpAddr", config.queryIp());
        fields.put("vnp_OrderInfo", "Kiem tra thanh toan " + payment.getId());
        fields.put("vnp_SecureHash", hmac(config.secret(), String.join("|", fields.values())));
        HttpHeaders headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            Map<String, String> response = http.exchange(VnpayProperties.SANDBOX_QUERY_URL, HttpMethod.POST,
                    new HttpEntity<>(fields, headers), new ParameterizedTypeReference<Map<String, String>>() {}).getBody();
            if (response == null || response.size() > 30 || response.values().stream().anyMatch(v -> v == null || v.length() > 1024)
                    || !matchesHash(response.get("vnp_SecureHash"), hmac(config.secret(), pipeResponse(response)))
                    || !merchant().equals(response.get("vnp_TmnCode")) || !payment.getId().equals(response.get("vnp_TxnRef"))
                    || !"querydr".equals(response.get("vnp_Command")))
                throw new PaymentGatewayException("Kết quả đối soát VNPay không xác minh được; chưa thay đổi thanh toán");
            if ("00".equals(response.get("vnp_ResponseCode"))) {
                requireResultFields(response);
                if (!"01".equals(response.get("vnp_TransactionType")))
                    throw new PaymentGatewayException("Đối soát không phải giao dịch thanh toán; cần kiểm tra thủ công");
            }
            return response;
        } catch (RestClientException | IllegalArgumentException e) {
            // Do not expose HTTP body, signed request, merchant credentials or provider internals.
            throw new PaymentGatewayException("Không đối soát được VNPay; giữ nguyên tài nguyên và thử lại sau");
        }
    }
    static String pipeResponse(Map<String, String> fields) {
        return QUERY_RESPONSE_FIELDS.stream().map(k -> value(fields, k)).collect(Collectors.joining("|"));
    }
    static String canonical(Map<String, String> fields) {
        return new TreeMap<>(fields).entrySet().stream().filter(e -> e.getValue() != null && !e.getValue().isEmpty())
                .map(e -> encode(e.getKey()) + "=" + encode(e.getValue())).collect(Collectors.joining("&"));
    }
    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    static String hmac(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA512"); mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) { throw new IllegalStateException("HMAC unavailable", e); }
    }
    private static boolean matchesHash(String actual, String expected) {
        if (actual == null || !actual.matches("[0-9a-fA-F]{128}")) return false;
        return MessageDigest.isEqual(HexFormat.of().parseHex(actual), HexFormat.of().parseHex(expected));
    }
    public static Instant paidAt(String value) {
        try { return LocalDateTime.parse(value, DATE).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant(); }
        catch (RuntimeException e) { throw new IllegalArgumentException("Ngày thanh toán VNPay không hợp lệ"); }
    }
    private static String value(Map<String, String> fields, String key) { return fields.getOrDefault(key, ""); }
    static void requireIp(String value) {
        // Numeric addresses only; never resolve a caller-provided hostname via DNS.
        if (value == null || value.length() > 45 || !(value.matches("[0-9]{1,3}(?:\\.[0-9]{1,3}){3}")
                || (value.contains(":") && value.matches("[0-9a-fA-F:.]+"))))
            throw new IllegalArgumentException("Thiếu IP hợp lệ; cấu hình VNPAY_QUERY_IP cho đối soát");
        if (!value.contains(":")) for (String part : value.split("\\."))
            if (Integer.parseInt(part) > 255) throw new IllegalArgumentException("IP không hợp lệ");
    }
}
