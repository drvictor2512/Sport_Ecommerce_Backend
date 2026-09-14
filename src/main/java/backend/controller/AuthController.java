package backend.controller;

import backend.dto.user.ApiResponse;
import backend.dto.user.RegisterRequest;
import backend.dto.user.UserDTO;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import backend.service.UserService;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final UserService userService;

    public AuthController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<UserDTO>> register(@Valid @RequestBody RegisterRequest request) {

        UserDTO user = userService.register(request);

        return ResponseEntity.ok( ApiResponse.success(user, "Đăng ký tài khoản thành công")
        );
    }
}
