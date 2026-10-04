package backend.dto.user;

import backend.validation.NonEmptyFile;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.web.multipart.MultipartFile;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UpdateProfileRequest {
    @NotBlank(message = "Tên đầy đủ không được để trống")
    private String fullName;
    private String phone;
    private String address;
    @NonEmptyFile
    @Schema(type = "string", format = "binary", description = "Bỏ qua để giữ avatar cũ; PNG/JPEG tối đa 2MB")
    private MultipartFile avatar;
}

