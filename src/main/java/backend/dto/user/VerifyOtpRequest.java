package backend.dto.user;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class VerifyOtpRequest {
    @NotBlank(message = "Email không được để trống")
    @Email(message = "Email không hợp lệ")
    @jakarta.validation.constraints.Size(max = 254, message = "Email tối đa 254 ký tự")
    private String email;

    public void setEmail(String email) { this.email = backend.util.AccountText.emailInput(email); }

    @NotBlank(message = "OTP không được để trống")
    @Pattern(regexp = "[0-9]{6}", message = "OTP phải gồm đúng 6 chữ số")
    private String otp;
}

