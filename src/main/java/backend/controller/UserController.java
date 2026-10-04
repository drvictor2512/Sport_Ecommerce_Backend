package backend.controller;

import backend.dto.user.ApiResponse;
import backend.dto.user.ChangePasswordRequest;
import backend.dto.user.UpdateProfileRequest;
import backend.dto.user.UserDTO;
import backend.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;


@RestController
@RequestMapping("/api/users")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Thành công")
@Tag(name = "Account", description = "Tài khoản hiện tại được xác định từ JWT, không nhận userId từ client")
@SecurityRequirement(name = "bearerAuth")
public class UserController {

    @Autowired
    private  UserService userService;

    @GetMapping("/me")
    @Operation(summary = "Thông tin tài khoản hiện tại")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy tài khoản")
    public ResponseEntity<ApiResponse<UserDTO>> getCurrentUser(Authentication authentication) {
        UserDTO user = userService.getUserById(authentication.getName());
        return ResponseEntity.ok(ApiResponse.success(user, "Lấy thông tin tài khoản thành công"));
    }

    @PutMapping("/password")
    @Operation(summary = "Đổi mật khẩu", description = "Cần mật khẩu cũ đúng, mật khẩu xác nhận khớp. Thành công thu hồi toàn bộ token cũ; đăng nhập lại để tiếp tục.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy tài khoản")
    public ResponseEntity<ApiResponse<Void>> changePassword(@Valid @RequestBody ChangePasswordRequest request, Authentication authentication) {
        String userId = authentication.getName();

        userService.changePassword(
                userId,
                request.getOldPassword(),
                request.getNewPassword(),
                request.getConfirmPassword()
        );

        return ResponseEntity.ok(ApiResponse.success(null, "Đổi mật khẩu thành công"));
    }
    @PutMapping(value = "/profile", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Cập nhật hồ sơ", description = "Multipart với fullName bắt buộc. Bỏ avatar để giữ ảnh cũ; ảnh mới phải là PNG/JPEG hợp lệ. Không đổi role/trạng thái tài khoản.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy tài khoản")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Hồ sơ đã thay đổi đồng thời")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "413", description = "Vượt dung lượng upload")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "502", description = "Dịch vụ ảnh không khả dụng")
    public ResponseEntity<ApiResponse<UserDTO>> updateProfile(
            @Valid @ModelAttribute UpdateProfileRequest request,
            Authentication authentication
    ) {

        String userId = authentication.getName();

        UserDTO user = userService.updateProfile(userId, request);
        return ResponseEntity.ok(
                ApiResponse.success(
                        user,
                        "Cập nhật thông tin thành công"
                )
        );
    }
}
