package backend.exception;

import backend.dto.user.ApiResponse;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindException;
import org.springframework.validation.ObjectError;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.BadCredentialsException;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {
    @Test
    void methodNotAllowedPreservesSupportedMethodsAndGenericError() {
        var response = handler.handleMethodNotAllowed(new org.springframework.web.HttpRequestMethodNotSupportedException("PATCH", java.util.List.of("GET", "PUT")));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getHeaders().getAllow()).containsExactlyInAnyOrder(HttpMethod.GET, HttpMethod.PUT);
        assertThat(((ApiResponse<?>) response.getBody()).getStatusCode()).isEqualTo(405);
    }

    @Test
    void httpFrameworkErrorsPreserveStatusWithoutInternalDetails() {
        var response = handler.handleHttpError(new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "private-detail"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(((ApiResponse<?>) response.getBody()).getMessage()).doesNotContain("private-detail");
    }
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void rejectedCredentialsReturn401AndBearerChallengeWithoutProfileData() {
        var response = handler.handleBadCredentialsException(new BadCredentialsException("Tài khoản không còn hợp lệ"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
        var body = (ApiResponse<?>) response.getBody();
        assertThat(body.isSuccess()).isFalse();
        assertThat(body.getStatusCode()).isEqualTo(401);
        assertThat(body.getData()).isNull();
    }

    @Test
    void resourceNotFoundReturns404WithBusinessMessage() {
        var response = handler.handleResourceNotFound(new ResourceNotFoundException("Không tìm thấy sản phẩm"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        var body = (ApiResponse<?>) response.getBody();
        assertThat(body.isSuccess()).isFalse();
        assertThat(body.getStatusCode()).isEqualTo(404);
        assertThat(body.getMessage()).isEqualTo("Không tìm thấy sản phẩm");
        assertThat(body.getData()).isNull();
    }

    @Test
    void missingStaticResourceReturns404WithoutEchoingPath() {
        var exception = new NoResourceFoundException(HttpMethod.GET, "private-resource-name", "private-resource-name");
        var response = handler.handleMissingEndpoint(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        var body = (ApiResponse<?>) response.getBody();
        assertThat(body.isSuccess()).isFalse();
        assertThat(body.getStatusCode()).isEqualTo(404);
        assertThat(body.getMessage()).isEqualTo("Không tìm thấy tài nguyên hoặc endpoint")
                .doesNotContain("private-resource-name");
    }

    @Test
    void missingMvcHandlerReturns404WithoutEchoingUrl() {
        var response = handler.handleMissingEndpoint(new NoHandlerFoundException(
                "GET", "/private-endpoint-name", new HttpHeaders()));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        var body = (ApiResponse<?>) response.getBody();
        assertThat(body.isSuccess()).isFalse();
        assertThat(body.getStatusCode()).isEqualTo(404);
        assertThat(body.getMessage()).doesNotContain("private-endpoint-name");
    }

    @Test
    void badArgumentDoesNotBecome404BecauseOfMessageText() {
        var response = handler.handleIllegalArgumentException(new IllegalArgumentException("Danh mục con không tồn tại"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        var body = (ApiResponse<?>) response.getBody();
        assertThat(body.isSuccess()).isFalse();
        assertThat(body.getStatusCode()).isEqualTo(400);
    }

    @Test
    void resourceConflictReturns409WithSafeBusinessMessage() {
        var response = handler.handleResourceConflict(new ResourceConflictException("Tên danh mục đã tồn tại"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        var body = (ApiResponse<?>) response.getBody();
        assertThat(body.isSuccess()).isFalse();
        assertThat(body.getStatusCode()).isEqualTo(409);
        assertThat(body.getMessage()).isEqualTo("Tên danh mục đã tồn tại");
    }

    @Test
    void duplicateKeyReturns409WithoutDatabaseDetails() {
        var response = handler.handleDuplicateKey(new DuplicateKeyException(
                "E11000 private-database.users email-secret@example.com"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        var body = (ApiResponse<?>) response.getBody();
        assertThat(body.isSuccess()).isFalse();
        assertThat(body.getStatusCode()).isEqualTo(409);
        assertThat(body.getMessage()).isEqualTo("Dữ liệu đã tồn tại hoặc bị trùng. Vui lòng kiểm tra lại")
                .doesNotContain("E11000", "private-database", "email-secret");
    }

    @Test
    void objectLevelValidationErrorsDoNotCauseClassCastException() {
        var errors = new BeanPropertyBindingResult(new Object(), "request");
        errors.addError(new ObjectError("request", "Invalid field combination"));

        var response = handler.handleValidationException(new BindException(errors));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(((ApiResponse<?>) response.getBody()).getErrors()).containsEntry("request", "Invalid field combination");
    }

    @Test
    void oversizedUploadReturns413WithApiResponse() {
        var response = handler.handleUploadTooLarge(new MaxUploadSizeExceededException(2 * 1024 * 1024));

        assertThat(response.getStatusCode().value()).isEqualTo(413);
        var body = (ApiResponse<?>) response.getBody();
        assertThat(body.isSuccess()).isFalse();
        assertThat(body.getStatusCode()).isEqualTo(413);
    }
}
