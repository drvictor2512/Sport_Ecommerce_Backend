package backend.dto.user;

import backend.model.UserEnum;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class UpdateAccountAccessRequest {
    @NotNull(message = "Quyền tài khoản không được để trống") private UserEnum role;
    @NotNull(message = "Trạng thái khóa không được để trống") private Boolean locked;
}
