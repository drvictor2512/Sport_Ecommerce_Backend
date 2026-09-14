package backend.service;


import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import java.util.Map;
@Service
public class ResendService {
    @Value("${app.resend.api-key}")
    private String apiKey;
    @Value("${app.resend.from-email}")
    private String fromEmail;
    private final RestTemplate restTemplate = new RestTemplate();
    public void sendOtpEmail(String email, String otp) {

        String url = "https://api.resend.com/emails";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(apiKey);

        String html = """
                <h2>Đặt lại mật khẩu</h2>
                <p>Mã OTP của bạn là:</p>
                <h1>%s</h1>
                <p>Mã OTP có hiệu lực trong 5 phút.</p>
                <p>Nếu bạn không yêu cầu đặt lại mật khẩu, hãy bỏ qua email này.</p>
                """.formatted(otp);

        Map<String, Object> body = Map.of(
                "from", fromEmail,
                "to", email,
                "subject", "Mã OTP đặt lại mật khẩu",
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