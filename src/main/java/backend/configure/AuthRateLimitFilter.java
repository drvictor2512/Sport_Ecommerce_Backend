package backend.configure;

import backend.exception.OtpRateLimitException;
import backend.service.AuthRateLimitService;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.Set;

@Component
@Order(-99) // Security/CORS run first; preflight and denied requests do not consume auth quota.
public class AuthRateLimitFilter extends OncePerRequestFilter {
    private static final Set<String> PATHS = Set.of("/api/auth/register", "/api/auth/resend-register", "/api/auth/login",
            "/api/auth/forgot-password", "/api/auth/reset-password", "/api/auth/verify-register", "/api/auth/refresh");
    private final AuthRateLimitService limiter;
    private final SecurityErrorHandler errors;

    public AuthRateLimitFilter(AuthRateLimitService limiter, SecurityErrorHandler errors) {
        this.limiter = limiter;
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath(); // Container-decoded path, including percent-encoded aliases.
        if (path == null || path.isEmpty()) path = request.getRequestURI().substring(request.getContextPath().length());
        return !"POST".equals(request.getMethod()) || !PATHS.contains(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        try {
            // Never trust a client-supplied X-Forwarded-For header.
            limiter.check(request.getRemoteAddr());
        } catch (OtpRateLimitException e) {
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(e.getRetryAfterSeconds()));
            errors.writeError(response, HttpStatus.TOO_MANY_REQUESTS, e.getMessage());
            return;
        } catch (DataAccessException e) {
            errors.writeError(response, HttpStatus.SERVICE_UNAVAILABLE, "Dịch vụ xác thực tạm thời không khả dụng");
            return;
        }
        chain.doFilter(request, response);
    }
}
