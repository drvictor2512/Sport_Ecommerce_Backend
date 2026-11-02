package backend.configure;

import backend.exception.OtpRateLimitException;
import backend.service.AuthRateLimitService;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.*;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthRateLimitFilterTest {
    @Test void encodedRouteCannotBypassTheLimiterWhenContainerDecodesIt() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/auth/%6cogin"); request.setServletPath("/api/auth/login");
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        verify(limiter).check("127.0.0.1");
    }
    private final AuthRateLimitService limiter = mock(AuthRateLimitService.class);
    private final FilterChain chain = mock(FilterChain.class);
    private final AuthRateLimitFilter filter = new AuthRateLimitFilter(limiter, new SecurityErrorHandler(JsonMapper.builder().build()));

    @Test void spoofedForwardedHeaderIsIgnored() throws Exception {
        var request = request("POST"); request.addHeader("X-Forwarded-For", "another-address");
        var response = new MockHttpServletResponse(); filter.doFilter(request, response, chain);
        verify(limiter).check("127.0.0.1"); verify(chain).doFilter(request, response);
    }
    @Test void limitProduces429RetryAfterAndDoesNotReachController() throws Exception {
        doThrow(new OtpRateLimitException("Too many requests", 42)).when(limiter).check(anyString());
        var response = new MockHttpServletResponse(); filter.doFilter(request("POST"), response, chain);
        assertThat(response.getStatus()).isEqualTo(429); assertThat(response.getHeader("Retry-After")).isEqualTo("42");
        assertThat(response.getContentAsString()).contains("\"statusCode\":429"); verifyNoInteractions(chain);
    }
    @Test void databaseFailureFailsClosedWith503() throws Exception {
        doThrow(new DataAccessResourceFailureException("private-connection-string")).when(limiter).check(anyString());
        var response = new MockHttpServletResponse(); filter.doFilter(request("POST"), response, chain);
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString()).doesNotContain("private-connection-string"); verifyNoInteractions(chain);
    }
    @Test void preflightDoesNotConsumeQuota() throws Exception {
        var request = request("OPTIONS"); var response = new MockHttpServletResponse(); filter.doFilter(request, response, chain);
        verifyNoInteractions(limiter); verify(chain).doFilter(request, response);
    }
    private MockHttpServletRequest request(String method) { return new MockHttpServletRequest(method, "/api/auth/forgot-password"); }
}
