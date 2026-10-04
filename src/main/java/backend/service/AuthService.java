package backend.service;

import backend.dto.user.LoginRequest;
import backend.dto.user.LoginResponse;
import backend.dto.user.TokenResponse;
import backend.dto.user.UserDTO;
import backend.model.User;
import backend.model.UserStatus;
import backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import backend.util.AccountText;

@Service
public class AuthService {
    @Autowired
    private  UserRepository userRepository;
    @Autowired
    private  PasswordEncoder passwordEncoder;
    @Autowired
    private TokenSessionService tokenSessionService;
    private static final String DUMMY_HASH = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(12)
            .encode("dummy-account-password-never-used-for-login");

    public LoginResponse login(LoginRequest request) {

        User user = userRepository.findByEmail(AccountText.emailKey(request.getEmail())).orElse(null);
        boolean matches = passwordEncoder.matches(request.getPassword(), user == null ? DUMMY_HASH : user.getPassword());
        if (!matches || user == null || user.isLocked() || user.getStatus() != UserStatus.ACTIVE || user.getRole() == null) {
            throw new BadCredentialsException("Email hoặc mật khẩu không đúng, hoặc tài khoản không thể đăng nhập");
        }

        user = userRepository.updateLoginMetadata(user, LocalDateTime.now(java.time.ZoneOffset.UTC));
        if (user == null) {
            throw new BadCredentialsException("Tài khoản hoặc mật khẩu đã thay đổi. Vui lòng đăng nhập lại");
        }
        TokenResponse tokens = tokenSessionService.start(user);
        UserDTO userDTO = convertToDTO(user);
        return LoginResponse.builder()
                .token(tokens.getToken())
                .refreshToken(tokens.getRefreshToken())
                .user(userDTO)
                .message("Đăng nhập thành công")
                .build();
    }

    public TokenResponse refreshToken(String refreshToken) {
        return tokenSessionService.refresh(refreshToken);
    }

    public void logout(String userId) {
        tokenSessionService.logoutAll(userId);
    }

    private UserDTO convertToDTO(User user) {
        return backend.mapper.UserMapper.toDTO(user);
    }
}
