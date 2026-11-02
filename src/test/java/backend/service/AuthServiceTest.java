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
    @Mock private TokenSessionService tokenSessionService;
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
        when(userRepository.updateLoginMetadata(eq(user), any())).thenAnswer(invocation -> {
            user.setLastLogin(invocation.getArgument(1));
            user.setFailedLoginAttempts(0);
            return user;
        });
        when(tokenSessionService.start(user)).thenReturn(new backend.dto.user.TokenResponse("access-token", "refresh-token"));

        LoginResponse response = authService.login(request);

        assertEquals("access-token", response.getToken());
        assertEquals("refresh-token", response.getRefreshToken());
        assertEquals(user.getId(), response.getUser().getId());
        assertNotNull(user.getLastLogin());
        assertEquals(0, user.getFailedLoginAttempts());
        verify(userRepository).updateLoginMetadata(eq(user), any());
        verify(userRepository, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(value = UserStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    void nonActiveUserCannotLogin(UserStatus status) {
        user.setStatus(status);
        when(passwordEncoder.matches(request.getPassword(), user.getPassword())).thenReturn(true);

        org.springframework.security.authentication.BadCredentialsException error = assertThrows(org.springframework.security.authentication.BadCredentialsException.class,
                () -> authService.login(request));

        if (status == UserStatus.PENDING_VERIFICATION) {
            assertTrue(error.getMessage().contains("không thể đăng nhập"));
        }
        assertNoSuccessfulLogin();
    }

    @Test
    void userWithMissingStatusCannotLogin() {
        user.setStatus(null);
        when(passwordEncoder.matches(request.getPassword(), user.getPassword())).thenReturn(true);

        assertThrows(org.springframework.security.authentication.BadCredentialsException.class, () -> authService.login(request));

        assertNoSuccessfulLogin();
    }

    @Test
    void lockedActiveUserCannotLogin() {
        user.setLocked(true);
        when(passwordEncoder.matches(request.getPassword(), user.getPassword())).thenReturn(true);

        assertThrows(org.springframework.security.authentication.BadCredentialsException.class, () -> authService.login(request));

        assertNoSuccessfulLogin();
    }

    @Test
    void incorrectPasswordCannotLogin() {
        when(passwordEncoder.matches(request.getPassword(), user.getPassword())).thenReturn(false);

        assertThrows(org.springframework.security.authentication.BadCredentialsException.class, () -> authService.login(request));

        assertNoSuccessfulLogin();
    }

    @Test
    void concurrentPasswordOrAccountChangePreventsTokenIssuance() {
        when(passwordEncoder.matches(request.getPassword(), user.getPassword())).thenReturn(true);
        assertThrows(org.springframework.security.authentication.BadCredentialsException.class, () -> authService.login(request));
        verify(userRepository).updateLoginMetadata(eq(user), any());
        verifyNoInteractions(jwtService);
        verify(userRepository, never()).save(any());
    }

    @Test
    void loginUsesFreshUserReturnedByConditionalUpdate() {
        when(passwordEncoder.matches(request.getPassword(), user.getPassword())).thenReturn(true);
        User fresh = User.builder().id(user.getId()).email(user.getEmail()).role(UserEnum.ADMIN)
                .status(UserStatus.ACTIVE).build();
        when(userRepository.updateLoginMetadata(eq(user), any())).thenReturn(fresh);
        when(tokenSessionService.start(fresh)).thenReturn(new backend.dto.user.TokenResponse("fresh-access-token", "fresh-refresh-token"));
        LoginResponse response = authService.login(request);
        assertEquals(UserEnum.ADMIN, response.getUser().getRole());
        assertEquals("fresh-access-token", response.getToken());
        verify(userRepository, never()).save(any());
    }

    private void assertNoSuccessfulLogin() {
        verify(userRepository, never()).save(any(User.class));
        verify(userRepository, never()).updateLoginMetadata(any(), any());
        verifyNoInteractions(jwtService);
        assertNull(user.getLastLogin());
        assertEquals(2, user.getFailedLoginAttempts());
    }
}
