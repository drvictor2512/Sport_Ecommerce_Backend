package backend.controller;

import backend.dto.user.ApiResponse;
import backend.dto.user.ChangePasswordRequest;
import backend.dto.user.UpdateProfileRequest;
import backend.dto.user.UserDTO;
import backend.service.UserService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;


@RestController
@RequestMapping("/api/users")
public class UserController {

    @Autowired
    private  UserService userService;

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<UserDTO>> getCurrentUser(Authentication authentication) {
        UserDTO user = userService.getUserById(authentication.getName());
        return ResponseEntity.ok(ApiResponse.success(user, "Lấy thông tin tài khoản thành công"));
    }

    @PutMapping("/password")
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
