package backend.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import java.util.Map;
@Service
public class ResendService {
    private final String apiKey;
    private final String fromEmail;
    private final RestTemplate restTemplate;

    @Autowired
    public ResendService(@Value("${app.resend.api-key}") String apiKey,
                         @Value("${app.resend.from-email}") String fromEmail,
                         @Value("${app.external.connect-timeout-ms:3000}") int connectTimeoutMs,
                         @Value("${app.external.read-timeout-ms:10000}") int readTimeoutMs) {
        this(apiKey, fromEmail, timedRestTemplate(connectTimeoutMs, readTimeoutMs));
    }

    static RestTemplate timedRestTemplate(int connectTimeoutMs, int readTimeoutMs) {
        if (connectTimeoutMs <= 0 || readTimeoutMs <= 0) {
            throw new IllegalArgumentException("External service timeouts must be positive");
        }
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeoutMs);
        factory.setReadTimeout(readTimeoutMs);
        return new RestTemplate(factory);
    }

    // Tests can supply a RestTemplate backed by a mock HTTP server.
    ResendService(String apiKey, String fromEmail, RestTemplate restTemplate) {
        this.apiKey = apiKey;
        this.fromEmail = fromEmail;
        this.restTemplate = restTemplate;
    }

    public void sendRegistrationOtpEmail(String email, String otp) {
        sendOtpEmail(email, otp, "Mã OTP xác thực tài khoản", "Xác thực tài khoản",
                "Nếu bạn không đăng ký tài khoản, hãy bỏ qua email này.");
    }

    public void sendPasswordResetOtpEmail(String email, String otp) {
        sendOtpEmail(email, otp, "Mã OTP đặt lại mật khẩu", "Đặt lại mật khẩu",
                "Nếu bạn không yêu cầu đặt lại mật khẩu, hãy bỏ qua email này.");
    }

    private void sendOtpEmail(String email, String otp, String subject, String heading, String warning) {

        String url = "https://api.resend.com/emails";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(apiKey);

        String html = """
                <h2>%s</h2>
                <p>Mã OTP của bạn là:</p>
                <h1>%s</h1>
                <p>Mã OTP có hiệu lực trong 5 phút.</p>
                <p>%s</p>
                """.formatted(heading, otp, warning);

        Map<String, Object> body = Map.of(
                "from", fromEmail,
                "to", email,
                "subject", subject,
                "html", html
        );

        HttpEntity<Map<String, Object>> request =
                new HttpEntity<>(body, headers);

        restTemplate.postForEntity(
                url,
                request,
                String.class
        );
    }
}
