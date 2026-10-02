package backend.service;

import backend.dto.user.LoginRequest;
import backend.dto.user.LoginResponse;
import backend.dto.user.TokenResponse;
import backend.dto.user.UserDTO;
import backend.model.User;
import backend.model.UserStatus;
import backend.repository.UserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
public class AuthService {
    @Autowired
    private  UserRepository userRepository;
    @Autowired
    private  PasswordEncoder passwordEncoder;
    @Autowired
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

        if (user.getStatus() == UserStatus.PENDING_VERIFICATION) {
            throw new IllegalArgumentException("Vui lòng xác thực email trước khi đăng nhập");
        }

        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new IllegalArgumentException("Tài khoản không hoạt động");
        }

        user = userRepository.updateLoginMetadata(user, LocalDateTime.now());
        if (user == null) {
            throw new IllegalArgumentException("Tài khoản hoặc mật khẩu đã thay đổi. Vui lòng đăng nhập lại");
        }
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

    public TokenResponse refreshToken(String refreshToken) {
        Claims claims;
        try {
            claims = jwtService.parseRefreshToken(refreshToken);
        } catch (JwtException | IllegalArgumentException e) {
            throw new BadCredentialsException("Refresh token không hợp lệ hoặc đã hết hạn");
        }

        User user = userRepository.findById(claims.getSubject())
                .orElseThrow(() -> new BadCredentialsException("Refresh token không hợp lệ hoặc đã hết hạn"));
        if (user.isLocked() || user.getStatus() != UserStatus.ACTIVE) {
            throw new BadCredentialsException("Tài khoản không hoạt động hoặc đang bị khóa");
        }

        // Keep the original refresh token so refreshing does not extend its lifetime.
        return new TokenResponse(jwtService.generateToken(user), refreshToken);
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
