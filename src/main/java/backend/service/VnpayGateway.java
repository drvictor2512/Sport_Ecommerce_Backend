package backend.service;

import backend.configure.VnpayProperties;
import backend.model.Payment;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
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
    private final VnpayProperties config;
    public VnpayGateway(VnpayProperties config) {
        this.config = config;
    }
    public void requireReady() { config.requireReady(); }
    public String merchant() { return config.merchant(); }
    public Instant expiresAt(Instant created) { return created.plusSeconds(config.expirationMinutes() * 60L); }
    public Instant releasableAt(Instant expiresAt) { return config.releasableAt(expiresAt); }
    public Instant releaseCutoff(Instant now) { return config.releaseCutoff(now); }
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
            throw new IllegalArgumentException("Địa chỉ IP thanh toán không hợp lệ");
        if (!value.contains(":")) for (String part : value.split("\\."))
            if (Integer.parseInt(part) > 255) throw new IllegalArgumentException("IP không hợp lệ");
    }
}
