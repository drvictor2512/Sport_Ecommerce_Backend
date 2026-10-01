package backend.service;

import backend.dto.user.LoginRequest;
import backend.dto.user.LoginResponse;
import backend.model.User;
import backend.model.UserEnum;
import backend.model.UserStatus;
import backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {
    @Mock
    private UserRepository userRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private JwtService jwtService;
    @InjectMocks
    private AuthService authService;

    private User user;
    private LoginRequest request;

    @BeforeEach
    void setUp() {
        user = User.builder()
                .id("user-id")
                .email("user@example.com")
                .password("password-hash")
                .role(UserEnum.USER)
                .status(UserStatus.ACTIVE)
                .failedLoginAttempts(2)
                .build();
        request = new LoginRequest("user@example.com", "correct-password");
        when(userRepository.findByEmail(request.getEmail())).thenReturn(Optional.of(user));
    }

    @Test
    void activeUserCanLogin() {
        when(passwordEncoder.matches(request.getPassword(), user.getPassword())).thenReturn(true);
        when(jwtService.generateToken(user)).thenReturn("access-token");
        when(jwtService.generateRefreshToken(user)).thenReturn("refresh-token");

        LoginResponse response = authService.login(request);

        assertEquals("access-token", response.getToken());
        assertEquals("refresh-token", response.getRefreshToken());
        assertEquals(user.getId(), response.getUser().getId());
        assertNotNull(user.getLastLogin());
        assertEquals(0, user.getFailedLoginAttempts());
        verify(userRepository).save(user);
    }

    @ParameterizedTest
    @EnumSource(value = UserStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    void nonActiveUserCannotLogin(UserStatus status) {
        user.setStatus(status);
        when(passwordEncoder.matches(request.getPassword(), user.getPassword())).thenReturn(true);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> authService.login(request));

        if (status == UserStatus.PENDING_VERIFICATION) {
            assertEquals("Vui lòng xác thực email trước khi đăng nhập", error.getMessage());
        }
        assertNoSuccessfulLogin();
    }

    @Test
    void userWithMissingStatusCannotLogin() {
        user.setStatus(null);
        when(passwordEncoder.matches(request.getPassword(), user.getPassword())).thenReturn(true);

        assertThrows(IllegalArgumentException.class, () -> authService.login(request));

        assertNoSuccessfulLogin();
    }

    @Test
    void lockedActiveUserCannotLogin() {
        user.setLocked(true);
        when(passwordEncoder.matches(request.getPassword(), user.getPassword())).thenReturn(true);

        assertThrows(IllegalArgumentException.class, () -> authService.login(request));

        assertNoSuccessfulLogin();
    }

    @Test
    void incorrectPasswordCannotLogin() {
        when(passwordEncoder.matches(request.getPassword(), user.getPassword())).thenReturn(false);

        assertThrows(IllegalArgumentException.class, () -> authService.login(request));

        assertNoSuccessfulLogin();
    }

    private void assertNoSuccessfulLogin() {
        verify(userRepository, never()).save(any(User.class));
        verifyNoInteractions(jwtService);
        assertNull(user.getLastLogin());
        assertEquals(2, user.getFailedLoginAttempts());
    }
}
