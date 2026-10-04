package backend.dto.user;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RegisterRequest {
    @Email(message = "Email phải hợp lệ")
    @NotBlank(message = "Email không được để trống")
    @jakarta.validation.constraints.Size(max = 254, message = "Email tối đa 254 ký tự")
    private String email;

    public void setEmail(String email) { this.email = backend.util.AccountText.emailInput(email); }

    @NotBlank(message = "Mật khẩu không được để trống")
    @Size(min = 8, message = "Mật khẩu phải có ít nhất 8 ký tự")
    @backend.validation.Utf8Password
    private String password;

    @NotBlank(message = "Xác nhận mật khẩu không được để trống")
    private String confirmPassword;

    @jakarta.validation.constraints.AssertTrue(message = "Mật khẩu xác nhận không khớp")
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isPasswordsMatching() { return password == null || confirmPassword == null || password.equals(confirmPassword); }

    @NotBlank(message = "Tên đầy đủ không được để trống")
    private String fullName;

    private String phone;

    private String address;
}

