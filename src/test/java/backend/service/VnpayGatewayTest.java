package backend.service;

import backend.configure.VnpayProperties;
import backend.exception.PaymentGatewayException;
import backend.model.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class VnpayGatewayTest {
    private final String secret = "unit-test-secret-only";
    private final String ref = "VP" + "a".repeat(64);
    private final Clock clock = Clock.fixed(Instant.parse("2026-10-06T01:00:00Z"), ZoneOffset.UTC);
    private VnpayGateway gateway;
    @BeforeEach void setup() {
        gateway = new VnpayGateway(config(VnpayProperties.SANDBOX_PAYMENT_URL, "http://localhost:8080/api/payments/vnpay/return"));
    }
    private VnpayProperties config(String url, String ret) { return new VnpayProperties("TEST0001", secret, url, ret, 15, 10); }
    private Payment payment() { return Payment.builder().id(ref).orderId("vnp_" + "a".repeat(64)).merchant("TEST0001")
            .amount(new BigDecimal("130001")).currency("VND").createdAt(clock.instant()).expiresAt(clock.instant().plusSeconds(900)).build(); }
    private Map<String, String> fields() {
        Map<String, String> f = new TreeMap<>();
        f.put("vnp_TmnCode", "TEST0001"); f.put("vnp_TxnRef", ref); f.put("vnp_Amount", "13000100");
        f.put("vnp_ResponseCode", "00"); f.put("vnp_TransactionStatus", "00"); f.put("vnp_TransactionNo", "123");
        f.put("vnp_PayDate", "20261006080000"); f.put("vnp_OrderInfo", "Thanh toan don hang: A & B");
        return f;
    }
    private static String sign(String data, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA512"); mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
        return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
    }
    private String canonical(Map<String,String> f) { return new TreeMap<>(f).entrySet().stream().filter(e -> !e.getValue().isEmpty())
            .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8)).collect(Collectors.joining("&")); }
    private MultiValueMap<String,String> signed(Map<String,String> fields) throws Exception {
        var p = new LinkedMultiValueMap<String,String>(); fields.forEach(p::add); p.add("vnp_SecureHash", sign(canonical(fields), secret)); return p;
    }
    @Test void urlIsSortedEncodedSignedInGMT7WithoutFloatingPoint() throws Exception {
        String url = gateway.paymentUrl(payment(), "127.0.0.1");
        assertThat(url).startsWith(VnpayProperties.SANDBOX_PAYMENT_URL + "?vnp_Amount=13000100&");
        assertThat(url).contains("vnp_CreateDate=20261006080000", "vnp_ExpireDate=20261006081500", "vnp_Version=2.1.0", "vnp_OrderType=other", "vnp_CurrCode=VND");
        String query = URI.create(url).getRawQuery(); int index = query.lastIndexOf("&vnp_SecureHash=");
        assertThat(query.substring(index + 16)).isEqualTo(sign(query.substring(0,index), secret));
        assertThat(url).doesNotContain(secret, "vnp_SecureHashType");
    }
    @Test void hmacMatchesIndependentRfc4231Sha512Vector() {
        assertThat(VnpayGateway.hmac("Jefe", "what do ya want for nothing?"))
                .isEqualTo("164b7a7bfcf819e2e395fbe73b56e0a387bd64222e831fd610270cd7ea2505549758bf75c05a994a6d034f65f8f0e6fdcaeab1a34d4a6b4b636e070a38bce737");
    }
    @Test void callbackEncodingRoundTripsSpacesPlusAmpersandAndUppercaseHash() throws Exception {
        var p = signed(fields()); p.set("vnp_SecureHash", p.getFirst("vnp_SecureHash").toUpperCase(Locale.ROOT));
        assertThat(gateway.verifiedCallback(p)).containsEntry("vnp_OrderInfo", "Thanh toan don hang: A & B");
    }
    @ParameterizedTest @ValueSource(strings={"vnp_Amount", "vnp_TmnCode", "vnp_TxnRef", "vnp_ResponseCode", "vnp_OrderInfo"})
    void tamperingFailsBeforeResultUse(String field) throws Exception {
        var p = signed(fields()); p.set(field, "tampered"); assertThatIllegalArgumentException().isThrownBy(() -> gateway.verifiedCallback(p));
    }
    @ParameterizedTest @ValueSource(strings={"vnp_Amount", "vnp_TxnRef", "vnp_SecureHash"})
    void repeatedParametersAreRejected(String field) throws Exception {
        var p = signed(fields()); p.add(field,p.getFirst(field)); assertThatIllegalArgumentException().isThrownBy(() -> gateway.verifiedCallback(p));
    }
    @Test void evenValidSignatureCannotSwitchMerchantOrCurrency() throws Exception {
        var f = fields(); f.put("vnp_TmnCode","OTHER001"); var p=signed(f);
        assertThatIllegalArgumentException().isThrownBy(() -> gateway.verifiedCallback(p));
        f.put("vnp_TmnCode","TEST0001"); f.put("vnp_CurrCode","USD"); var usd=signed(f);
        assertThatIllegalArgumentException().isThrownBy(() -> gateway.verifiedCallback(usd));
    }
    @ParameterizedTest @ValueSource(strings={"0","-1","1.5","10000000000"})
    void invalidOrOverLimitAmountRejected(String value) { assertThatIllegalArgumentException().isThrownBy(() -> VnpayGateway.providerAmount(new BigDecimal(value))); }
    @Test void amountBoundaryIsExact() { assertThat(VnpayGateway.providerAmount(new BigDecimal("9999999999"))).isEqualTo("999999999900"); }
    @ParameterizedTest @ValueSource(strings={"https://pay.vnpay.vn/vpcpay.html", "https://sandbox.vnpayment.vn.evil.test/paymentv2/vpcpay.html", "http://sandbox.vnpayment.vn/paymentv2/vpcpay.html"})
    void sandboxCannotBeRedirectedToOtherHostsOrProduction(String url) { assertThatThrownBy(() -> config(url,"https://shop.test/return").requireReady()).isInstanceOf(PaymentGatewayException.class); }
    @ParameterizedTest @ValueSource(strings={"javascript:alert(1)", "http://shop.test/return", "https://user:pass@shop.test/return", "https://shop.test/return?x=1", "https://shop.test/return#x"})
    void unsafeReturnUrlsRejected(String url) { assertThatThrownBy(() -> config(VnpayProperties.SANDBOX_PAYMENT_URL,url).requireReady()).isInstanceOf(PaymentGatewayException.class); }
    @Test void missingConfigIsOptionalUntilUsed() {
        var c = new VnpayProperties("","","","",15,10); assertThatThrownBy(c::requireReady).isInstanceOf(PaymentGatewayException.class);
    }
    @Test void paidAtUsesGMT7AndStrictCalendar() {
        assertThat(VnpayGateway.paidAt("20261006080000")).isEqualTo(clock.instant());
        assertThatIllegalArgumentException().isThrownBy(() -> VnpayGateway.paidAt("20260230080000"));
    }
}
