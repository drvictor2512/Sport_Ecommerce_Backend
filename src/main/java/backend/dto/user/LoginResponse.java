package backend.dto.user;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import io.swagger.v3.oas.annotations.media.Schema;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LoginResponse {
    @Schema(description = "Access JWT: dán giá trị này vào Authorize (không thêm Bearer)")
    private String token;
    @Schema(description = "Chỉ gửi trong body /api/auth/refresh; không dùng ở Authorize")
    private String refreshToken;
    private UserDTO user;
    private String message;
}

