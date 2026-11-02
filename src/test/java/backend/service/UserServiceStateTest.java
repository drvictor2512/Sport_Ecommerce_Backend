package backend.service;

import backend.dto.user.UpdateProfileRequest;
import backend.model.User;
import backend.model.UserEnum;
import backend.model.UserStatus;
import backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.authentication.BadCredentialsException;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceStateTest {
    @Mock private UserRepository repository;
    @Mock private PasswordEncoder encoder;
    @Mock private MediaService cloudinary;
    @Mock private OtpService otpService;
    @InjectMocks private UserService service;
    private User user;

    @BeforeEach
    void setUp() {
        user = User.builder().id("user-id").password("old-password-hash").avatar("old-avatar")
                .otp("current-otp-hash").otpSendCount(3).status(UserStatus.ACTIVE).build();
    }

    @AfterEach
    void doesNotReplaceTheUserDocument() {
        verify(repository, never()).save(any());
    }

    @Test
    void profileWithoutNewAvatarUsesPartialUpdateAndKeepsOtpState() {
        when(repository.findById(user.getId())).thenReturn(Optional.of(user));
        when(repository.updateProfileFields(user, false, null)).thenReturn(user);
        UpdateProfileRequest request = new UpdateProfileRequest();
        request.setFullName("New name");
        var response = service.updateProfile(user.getId(), request);
        assertEquals("New name", response.getFullName());
        assertEquals("old-avatar", response.getAvatar());
        assertEquals("current-otp-hash", user.getOtp());
        assertEquals(3, user.getOtpSendCount());
        verifyNoInteractions(cloudinary);
    }

    @Test
    void uploadedAvatarUsesTheExplicitAvatarUpdate() {
        when(repository.findById(user.getId())).thenReturn(Optional.of(user));
        when(repository.updateProfileFields(user, true, null)).thenReturn(user);
        UpdateProfileRequest request = new UpdateProfileRequest();
        request.setFullName("Name");
        request.setAvatar(new MockMultipartFile("avatar", "avatar.png", "image/png", new byte[]{1}));
        when(cloudinary.uploadImages(java.util.List.of(request.getAvatar())))
                .thenReturn(java.util.List.of(new CloudinaryService.UploadedImage("new-avatar", "new-id")));
        assertEquals("new-avatar", service.updateProfile(user.getId(), request).getAvatar());
    }

    @Test
    void deletedUserDuringProfileUpdateIsNotReportedAsSuccess() {
        when(repository.findById(user.getId())).thenReturn(Optional.of(user));
        assertThrows(backend.exception.ResourceConflictException.class, () -> service.updateProfile(user.getId(), new UpdateProfileRequest()));
    }

    @Test
    void changingPasswordUsesCompareAndSetInsteadOfMutatingTheSnapshot() {
        preparePasswordChange();
        when(repository.changePasswordIfUnchanged(eq(user), eq("new-password-hash"), any())).thenReturn(true);
        service.changePassword(user.getId(), "old-password", "new-password", "new-password");
        assertEquals("old-password-hash", user.getPassword());
        verify(repository).changePasswordIfUnchanged(eq(user), eq("new-password-hash"), any());
    }

    @Test
    void changedPasswordOrStatusDuringWriteIsRejected() {
        preparePasswordChange();
        assertThrows(IllegalArgumentException.class,
                () -> service.changePassword(user.getId(), "old-password", "new-password", "new-password"));
    }

    @Test
    void invalidOldPasswordDoesNotUpdateState() {
        when(repository.findById(user.getId())).thenReturn(Optional.of(user));
        assertThrows(IllegalArgumentException.class,
                () -> service.changePassword(user.getId(), "wrong-password", "new-password", "new-password"));
        verify(repository, never()).changePasswordIfUnchanged(any(), anyString(), any());
    }

    @Test
    void resendDelegatesToOtpService() {
        service.resendRegister("user@example.com");
        verify(otpService).resendRegister("user@example.com");
        verifyNoInteractions(repository);
    }

    @Test
    void readingCurrentProfileMapsDtoWithoutChangingUserState() {
        user.setStatus(UserStatus.ACTIVE);
        user.setRole(UserEnum.USER);
        user.setEmail("user@example.com");
        user.setFullName("Student");
        user.setPhone("0123456789");
        user.setAddress("Test address");
        LocalDateTime originalTime = LocalDateTime.of(2026, 10, 1, 8, 0);
        user.setCreatedAt(originalTime);
        user.setUpdatedAt(originalTime);
        user.setLastLogin(originalTime);
        when(repository.findById(user.getId())).thenReturn(Optional.of(user));

        var response = service.getUserById(user.getId());

        assertEquals(user.getId(), response.getId());
        assertEquals(user.getEmail(), response.getEmail());
        assertEquals(user.getFullName(), response.getFullName());
        assertEquals(user.getPhone(), response.getPhone());
        assertEquals(user.getAddress(), response.getAddress());
        assertEquals(user.getAvatar(), response.getAvatar());
        assertEquals(user.getRole(), response.getRole());
        assertEquals(UserStatus.ACTIVE, response.getStatus());
        assertEquals(originalTime, response.getCreatedAt());
        assertEquals(originalTime, response.getUpdatedAt());
        assertEquals(originalTime, response.getLastLogin());
        assertEquals("old-password-hash", user.getPassword());
        assertEquals("current-otp-hash", user.getOtp());
        assertEquals(3, user.getOtpSendCount());
        assertEquals(originalTime, user.getUpdatedAt());
        assertEquals(originalTime, user.getLastLogin());
        verify(repository).findById(user.getId());
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(encoder, cloudinary, otpService);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t", "\u2003"})
    void currentProfileRejectsBlankIdentityWithoutQueryingDatabase(String id) {
        assertThrows(BadCredentialsException.class, () -> service.getUserById(id));

        verifyNoInteractions(repository, encoder, cloudinary, otpService);
    }

    @Test
    void deletedAccountCannotBeReadUsingAnOldIdentity() {
        var exception = assertThrows(BadCredentialsException.class, () -> service.getUserById("deleted-id"));

        assertEquals("Tài khoản không còn hợp lệ. Vui lòng đăng nhập lại", exception.getMessage());
        verify(repository).findById("deleted-id");
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(encoder, cloudinary, otpService);
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(value = UserStatus.class, names = {"INACTIVE", "LOCKED", "PENDING_VERIFICATION"})
    void currentProfileRequiresActiveAccount(UserStatus status) {
        user.setStatus(status);
        when(repository.findById(user.getId())).thenReturn(Optional.of(user));

        var exception = assertThrows(BadCredentialsException.class, () -> service.getUserById(user.getId()));

        assertEquals("Tài khoản không còn hợp lệ. Vui lòng đăng nhập lại", exception.getMessage());
        verify(repository).findById(user.getId());
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(encoder, cloudinary, otpService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"absent", "past", "future"})
    void currentProfileDoesNotAutomaticallyUnlockAnAccount(String expiry) {
        user.setStatus(UserStatus.ACTIVE);
        user.setLocked(true);
        user.setLockedUntil(switch (expiry) {
            case "past" -> LocalDateTime.now().minusDays(1);
            case "future" -> LocalDateTime.now().plusDays(1);
            default -> null;
        });
        when(repository.findById(user.getId())).thenReturn(Optional.of(user));

        assertThrows(BadCredentialsException.class, () -> service.getUserById(user.getId()));

        assertTrue(user.isLocked());
        verify(repository).findById(user.getId());
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(encoder, cloudinary, otpService);
    }

    private void preparePasswordChange() {
        when(repository.findById(user.getId())).thenReturn(Optional.of(user));
        when(encoder.matches("old-password", user.getPassword())).thenReturn(true);
        when(encoder.encode("new-password")).thenReturn("new-password-hash");
    }
}
