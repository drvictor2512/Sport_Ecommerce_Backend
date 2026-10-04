package backend.dto.user;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import io.swagger.v3.oas.annotations.media.Schema;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LoginRequest {
    @Email(message = "Email phải hợp lệ")
    @NotBlank(message = "Email không được để trống")
    @jakarta.validation.constraints.Size(max = 254, message = "Email tối đa 254 ký tự")
    @Schema(example = "student@example.com")
    private String email;

    public void setEmail(String email) { this.email = backend.util.AccountText.emailInput(email); }

    @NotBlank(message = "Mật khẩu không được để trống")
    @backend.validation.Utf8Password
    @Schema(format = "password", description = "Mật khẩu của tài khoản đã xác thực; giá trị demo không phải tài khoản có sẵn", example = "Demo@12345")
    private String password;
}

