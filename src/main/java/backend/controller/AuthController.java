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

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    @Autowired
    private  UserService userService;
    @Autowired
    private  AuthService authService;


    @PostMapping("/register")
    public ResponseEntity<ApiResponse<Void>> register(@Valid @RequestBody RegisterRequest request) {
        userService.register(request);

        return ResponseEntity.ok(
                ApiResponse.success(null, "Đăng ký thành công. Vui lòng kiểm tra email để nhập OTP")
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
        userService.resendRegister(request.getEmail());
        return ResponseEntity.ok(ApiResponse.success(null, "Mã OTP xác thực mới đã được gửi đến email"));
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

    @PostMapping("/forgot-password")
    public ResponseEntity<ApiResponse<Void>> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {

        userService.forgotPassword(request.getEmail());

        return ResponseEntity.ok(
                ApiResponse.success(
                        null,
                        "Mã OTP đã được gửi đến email"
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
