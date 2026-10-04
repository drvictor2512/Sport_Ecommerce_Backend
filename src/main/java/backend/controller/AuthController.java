package backend.controller;

import backend.dto.user.*;
import backend.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import backend.service.UserService;
import org.springframework.security.core.Authentication;
import backend.service.OtpRequestService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/auth")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Thành công")
@Tag(name = "Authentication", description = "Đăng ký/OTP, đăng nhập và token. Chỉ logout yêu cầu access token.")
public class AuthController {
    @Autowired
    private  UserService userService;
    @Autowired
    private  AuthService authService;
    @Autowired
    private OtpRequestService otpRequestService;


    @PostMapping("/register")
    @Operation(summary = "Yêu cầu đăng ký", description = "Xử lý email bất đồng bộ; 202 chỉ xác nhận tiếp nhận, không xác nhận email đã gửi hay tài khoản tồn tại. Dùng verify-register để kích hoạt.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "202", description = "Đã tiếp nhận yêu cầu")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Vượt giới hạn yêu cầu xác thực")
    public ResponseEntity<ApiResponse<Void>> register(@Valid @RequestBody RegisterRequest request) {
        otpRequestService.register(request);

        return ResponseEntity.accepted().body(
                ApiResponse.success(null, "Nếu yêu cầu đăng ký hợp lệ, bạn sẽ nhận được email xác thực", 202)
        );
    }
    @PostMapping("/verify-register")
    @Operation(summary = "Xác thực OTP đăng ký", description = "OTP chỉ dùng cho mục đích đăng ký, có thời hạn và giới hạn số lần thử.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Vượt giới hạn yêu cầu hoặc số lần thử OTP")
    public ResponseEntity<ApiResponse<Void>> verifyRegister(
            @Valid @RequestBody VerifyOtpRequest request
    ) {
        userService.verifyRegister(
                request.getEmail(),
                request.getOtp()
        );

        return ResponseEntity.ok(
                ApiResponse.success(null, "Xác thực tài khoản thành công")
        );
    }

    @PostMapping("/resend-register")
    @Operation(summary = "Yêu cầu gửi lại OTP đăng ký", description = "Luôn trả cùng thông báo khi tiếp nhận, không tiết lộ tài khoản. Gửi email bất đồng bộ và có cooldown.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "202", description = "Đã tiếp nhận yêu cầu")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Vượt giới hạn yêu cầu xác thực")
    public ResponseEntity<ApiResponse<Void>> resendRegister(@Valid @RequestBody ResendRegisterRequest request) {
        otpRequestService.resend(request.getEmail());
        return ResponseEntity.accepted().body(ApiResponse.success(null, "Nếu tài khoản đủ điều kiện, bạn sẽ nhận được email xác thực", 202));
    }

    @PostMapping("/login")
    @Operation(summary = "Đăng nhập", description = "data.token là access token cho Authorize; data.refreshToken chỉ dùng ở /refresh. Tài khoản phải được xác thực và không bị khóa.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Thông tin đăng nhập không hợp lệ hoặc tài khoản không được phép đăng nhập")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Vượt giới hạn yêu cầu xác thực")
    public ResponseEntity<ApiResponse<LoginResponse>> login(@Valid @RequestBody LoginRequest request) {

        LoginResponse response = authService.login(request);

        return ResponseEntity.ok(
                ApiResponse.success(
                        response,
                        "Đăng nhập thành công"
                )
        );
    }
    @PostMapping("/refresh")
    @Operation(summary = "Luân chuyển refresh token", description = "Gửi refreshToken trong JSON, không cần Bearer header. Token cũ chỉ dùng một lần; lưu data.token và data.refreshToken mới. Tái sử dụng token cũ có thể thu hồi phiên liên quan.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Refresh token hết hạn, sai hoặc đã bị thu hồi")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Vượt giới hạn yêu cầu xác thực")
    public ResponseEntity<ApiResponse<TokenResponse>> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        TokenResponse response = authService.refreshToken(request.getRefreshToken());
        return ResponseEntity.ok(ApiResponse.success(response, "Làm mới access token thành công"));
    }

    @PostMapping("/logout")
    @Operation(summary = "Đăng xuất mọi thiết bị", description = "Thu hồi token của tài khoản hiện tại, không chỉ phiên đang gọi.")
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<ApiResponse<Void>> logout(Authentication authentication) {
        authService.logout(authentication.getName());
        return ResponseEntity.ok(ApiResponse.success(null, "Đã đăng xuất khỏi tất cả thiết bị"));
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Yêu cầu OTP đặt lại mật khẩu", description = "202 là tiếp nhận xử lý bất đồng bộ, không tiết lộ email có tồn tại và không đảm bảo email đã được gửi.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "202", description = "Đã tiếp nhận yêu cầu")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Vượt giới hạn yêu cầu xác thực")
    public ResponseEntity<ApiResponse<Void>> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {

        otpRequestService.forgot(request.getEmail());

        return ResponseEntity.accepted().body(
                ApiResponse.success(
                        null,
                        "Nếu tài khoản đủ điều kiện, bạn sẽ nhận được email đặt lại mật khẩu", 202
                )
        );
    }
    @PostMapping("/reset-password")
    @Operation(summary = "Đặt lại mật khẩu bằng OTP", description = "OTP phải có mục đích đặt lại mật khẩu. Mật khẩu xác nhận phải khớp; đổi thành công thu hồi toàn bộ token cũ.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Vượt giới hạn yêu cầu hoặc số lần thử OTP")
    public ResponseEntity<ApiResponse<Void>> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {

        userService.resetPassword(
                request.getEmail(),
                request.getOtp(),
                request.getNewPassword(),
                request.getConfirmPassword()
        );

        return ResponseEntity.ok(ApiResponse.success(null, "Đặt lại mật khẩu thành công")
        );
    }
}
