package backend.dto.user;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LoginRequest {
    @Email(message = "Email phải hợp lệ")
    @NotBlank(message = "Email không được để trống")
    @jakarta.validation.constraints.Size(max = 254, message = "Email tối đa 254 ký tự")
    private String email;

    public void setEmail(String email) { this.email = backend.util.AccountText.emailInput(email); }

    @NotBlank(message = "Mật khẩu không được để trống")
    @backend.validation.Utf8Password
    private String password;
}

