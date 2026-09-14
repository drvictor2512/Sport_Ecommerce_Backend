package backend.service;

import backend.dto.user.LoginRequest;
import backend.dto.user.LoginResponse;
import backend.dto.user.UserDTO;
import backend.model.User;
import backend.repository.UserRepository;
import jakarta.inject.Inject;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
public class AuthService {
    @Inject
    private  UserRepository userRepository;
    @Inject
    private  PasswordEncoder passwordEncoder;
    @Inject
    private  JwtService jwtService;

    public LoginResponse login(LoginRequest request) {

        User user = userRepository.findByEmail(request.getEmail())
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Email hoặc mật khẩu không đúng"
                        )
                );

        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new IllegalArgumentException(
                    "Email hoặc mật khẩu không đúng"
            );
        }

        if (user.isLocked()) {
            throw new IllegalArgumentException(
                    "Tài khoản đang bị khóa"
            );
        }

        user.setLastLogin(LocalDateTime.now());
        user.setFailedLoginAttempts(0);
        userRepository.save(user);
        String token = jwtService.generateToken(user);
        String refreshToken = jwtService.generateRefreshToken(user);
        UserDTO userDTO = convertToDTO(user);
        return LoginResponse.builder()
                .token(token)
                .refreshToken(refreshToken)
                .user(userDTO)
                .message("Đăng nhập thành công")
                .build();
    }

    private UserDTO convertToDTO(User user) {

        return UserDTO.builder()
                .id(user.getId())
                .email(user.getEmail())
                .fullName(user.getFullName())
                .phone(user.getPhone())
                .address(user.getAddress())
                .avatar(user.getAvatar())
                .role(user.getRole())
                .status(user.getStatus())
                .createdAt(user.getCreatedAt())
                .updatedAt(user.getUpdatedAt())
                .lastLogin(user.getLastLogin())
                .build();
    }
}