package backend.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestTemplate;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class ResendServiceTest {
    private MockRestServiceServer server;
    private ResendService resendService;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        resendService = new ResendService("test-api-key", "Shop <test@example.com>", restTemplate);
    }

    @Test
    void registrationEmailHasRegistrationSubjectAndInstructions() {
        expectEmailRequest()
                .andExpect(jsonPath("$.subject").value("Mã OTP xác thực tài khoản"))
                .andExpect(jsonPath("$.html").value(containsString("<h2>Xác thực tài khoản</h2>")))
                .andExpect(jsonPath("$.html").value(containsString("Nếu bạn không đăng ký tài khoản")))
                .andExpect(jsonPath("$.html").value(not(containsString("Đặt lại mật khẩu"))))
                .andRespond(withSuccess("{\"id\":\"test-email-id\"}", MediaType.APPLICATION_JSON));

        resendService.sendRegistrationOtpEmail("user@example.com", "012345");

        server.verify();
    }

    @Test
    void passwordResetEmailHasResetSubjectAndInstructions() {
        expectEmailRequest()
                .andExpect(jsonPath("$.subject").value("Mã OTP đặt lại mật khẩu"))
                .andExpect(jsonPath("$.html").value(containsString("<h2>Đặt lại mật khẩu</h2>")))
                .andExpect(jsonPath("$.html").value(containsString("Nếu bạn không yêu cầu đặt lại mật khẩu")))
                .andExpect(jsonPath("$.html").value(not(containsString("Xác thực tài khoản"))))
                .andRespond(withSuccess("{\"id\":\"test-email-id\"}", MediaType.APPLICATION_JSON));

        resendService.sendPasswordResetOtpEmail("user@example.com", "012345");

        server.verify();
    }

    @Test
    void failedEmailRequestIsNotSilentlyReportedAsSuccess() {
        expectEmailRequest().andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThrows(HttpServerErrorException.class,
                () -> resendService.sendRegistrationOtpEmail("user@example.com", "012345"));

        server.verify();
    }

    private org.springframework.test.web.client.ResponseActions expectEmailRequest() {
        return server.expect(requestTo("https://api.resend.com/emails"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-api-key"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.from").value("Shop <test@example.com>"))
                .andExpect(jsonPath("$.to").value("user@example.com"))
                .andExpect(jsonPath("$.html").value(containsString("<h1>012345</h1>")))
                .andExpect(jsonPath("$.html").value(containsString("5 phút")));
    }
}
