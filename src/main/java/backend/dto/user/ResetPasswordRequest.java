package backend.dto.user;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ResetPasswordRequest {
    @NotBlank(message = "Email không được để trống")
    @Email(message = "Email không hợp lệ")
    @jakarta.validation.constraints.Size(max = 254, message = "Email tối đa 254 ký tự")
    private String email;

    public void setEmail(String email) { this.email = backend.util.AccountText.emailInput(email); }

    @NotBlank(message = "OTP không được để trống")
    @Pattern(regexp = "[0-9]{6}", message = "OTP phải gồm đúng 6 chữ số")
    private String otp;

    @NotBlank(message = "Mật khẩu mới không được để trống")
    @Size(min = 8, message = "Mật khẩu phải có ít nhất 8 ký tự")
    @backend.validation.Utf8Password
    private String newPassword;

    @NotBlank(message = "Xác nhận mật khẩu không được để trống")
    private String confirmPassword;

    @jakarta.validation.constraints.AssertTrue(message = "Mật khẩu xác nhận không khớp")
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isPasswordsMatching() { return newPassword == null || confirmPassword == null || newPassword.equals(confirmPassword); }
}

