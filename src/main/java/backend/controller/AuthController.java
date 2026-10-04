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

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    @Autowired
    private  UserService userService;
    @Autowired
    private  AuthService authService;
    @Autowired
    private OtpRequestService otpRequestService;


    @PostMapping("/register")
    public ResponseEntity<ApiResponse<Void>> register(@Valid @RequestBody RegisterRequest request) {
        otpRequestService.register(request);

        return ResponseEntity.accepted().body(
                ApiResponse.success(null, "Nếu yêu cầu đăng ký hợp lệ, bạn sẽ nhận được email xác thực", 202)
        );
    }
    @PostMapping("/verify-register")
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
    public ResponseEntity<ApiResponse<Void>> resendRegister(@Valid @RequestBody ResendRegisterRequest request) {
        otpRequestService.resend(request.getEmail());
        return ResponseEntity.accepted().body(ApiResponse.success(null, "Nếu tài khoản đủ điều kiện, bạn sẽ nhận được email xác thực", 202));
    }

    @PostMapping("/login")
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
    public ResponseEntity<ApiResponse<TokenResponse>> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        TokenResponse response = authService.refreshToken(request.getRefreshToken());
        return ResponseEntity.ok(ApiResponse.success(response, "Làm mới access token thành công"));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(Authentication authentication) {
        authService.logout(authentication.getName());
        return ResponseEntity.ok(ApiResponse.success(null, "Đã đăng xuất khỏi tất cả thiết bị"));
    }

    @PostMapping("/forgot-password")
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
