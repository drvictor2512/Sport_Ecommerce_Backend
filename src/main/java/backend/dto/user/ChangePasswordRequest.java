package backend.dto.user;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChangePasswordRequest {
    @NotBlank(message = "Mật khẩu cũ không được để trống")
    private String oldPassword;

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

