package backend.service;

import backend.dto.user.RegisterRequest;
import backend.model.OtpPurpose;
import backend.model.User;
import backend.model.UserEnum;
import backend.model.UserStatus;
import backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceOtpTest {
    private static final String EMAIL = "user@example.com";
    private static final String OTP = "012345";
    private static final String NEW_PASSWORD = "new-password";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 2, 13, 0);

    @Mock
    private UserRepository userRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private ResendService resendService;
    @Mock
    private CloudinaryService cloudinaryService;
    @InjectMocks
    private UserService userService;

    private User user;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
        ReflectionTestUtils.setField(userService, "otpService",
                new OtpService(userRepository, passwordEncoder, resendService, clock));
        user = User.builder()
                .id("user-id")
                .email(EMAIL)
                .password("old-password-hash")
                .role(UserEnum.USER)
                .status(UserStatus.ACTIVE)
                .otp("otp-hash")
                .otpExpiredAt(NOW.plusMinutes(5))
                .otpPurpose(OtpPurpose.RESET_PASSWORD)
                .build();
    }

    @Test
    void registrationSavesEncodedOtpAndSendsRegistrationEmail() {
        stubEncoding();
        stubRegistrationSave();
        LocalDateTime before = NOW;

        userService.register(registerRequest());

        LocalDateTime after = NOW;
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        ArgumentCaptor<String> sentOtp = ArgumentCaptor.forClass(String.class);
        verify(userRepository).save(saved.capture());
        verify(resendService).sendRegistrationOtpEmail(eq(EMAIL), sentOtp.capture());
        assertTrue(sentOtp.getValue().matches("[0-9]{6}"));
        assertEquals("encoded:" + sentOtp.getValue(), saved.getValue().getOtp());
        assertNotEquals(sentOtp.getValue(), saved.getValue().getOtp());
        assertEquals("encoded:password", saved.getValue().getPassword());
        assertEquals(OtpPurpose.REGISTER, saved.getValue().getOtpPurpose());
        assertEquals(UserStatus.PENDING_VERIFICATION, saved.getValue().getStatus());
        assertEquals(UserEnum.USER, saved.getValue().getRole());
        assertFiveMinuteExpiry(saved.getValue(), before, after);
        verifyNoMoreInteractions(resendService);
    }

    @Test
    @ResourceLock(Resources.LOCALE)
    void generatedOtpUsesAsciiDigitsEvenWithArabicDefaultLocale() {
        Locale previousLocale = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"));
            stubEncoding();
            stubRegistrationSave();

            userService.register(registerRequest());

            verify(resendService).sendRegistrationOtpEmail(eq(EMAIL), matches("[0-9]{6}"));
        } finally {
            Locale.setDefault(previousLocale);
        }
    }

    @Test
    void duplicateRegistrationDoesNotIssueOtpOrSendEmail() {
        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);

        assertThrows(IllegalArgumentException.class, () -> userService.register(registerRequest()));

        assertNoWriteOrEmail();
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void mismatchedRegistrationPasswordsDoNotIssueOtpOrSendEmail() {
        RegisterRequest request = registerRequest();
        request.setConfirmPassword("different-password");

        assertThrows(IllegalArgumentException.class, () -> userService.register(request));

        assertNoWriteOrEmail();
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void forgotPasswordSavesEncodedResetOtpAndSendsResetEmail() {
        findUser();
        stubEncoding();
        stubIssue();
        LocalDateTime before = NOW;

        userService.forgotPassword(EMAIL);

        LocalDateTime after = NOW;
        ArgumentCaptor<String> sentOtp = ArgumentCaptor.forClass(String.class);
        verify(resendService).sendPasswordResetOtpEmail(eq(EMAIL), sentOtp.capture());
        verify(userRepository).replaceOtp(eq(user), anyString(), eq(OtpPurpose.RESET_PASSWORD),
                eq(NOW), eq(NOW), eq(1));
        verify(userRepository, never()).save(any(User.class));
        assertTrue(sentOtp.getValue().matches("[0-9]{6}"));
        assertEquals("encoded:" + sentOtp.getValue(), user.getOtp());
        assertNotEquals(sentOtp.getValue(), user.getOtp());
        assertEquals(OtpPurpose.RESET_PASSWORD, user.getOtpPurpose());
        assertEquals("old-password-hash", user.getPassword());
        assertFiveMinuteExpiry(user, before, after);
        verifyNoMoreInteractions(resendService);
    }

    @ParameterizedTest
    @EnumSource(value = UserStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    void nonActiveUserCannotRequestOrUsePasswordReset(UserStatus status) {
        user.setStatus(status);
        user.setOtpPurpose(OtpPurpose.REGISTER);
        LocalDateTime originalExpiry = user.getOtpExpiredAt();
        findUser();

        assertThrows(IllegalArgumentException.class, () -> userService.forgotPassword(EMAIL));
        assertThrows(IllegalArgumentException.class,
                () -> userService.resetPassword(EMAIL, OTP, NEW_PASSWORD, NEW_PASSWORD));

        assertEquals("otp-hash", user.getOtp());
        assertEquals(originalExpiry, user.getOtpExpiredAt());
        assertEquals(OtpPurpose.REGISTER, user.getOtpPurpose());
        assertEquals("old-password-hash", user.getPassword());
        assertNoWriteOrEmail();
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void userWithMissingStatusCannotRequestOrUsePasswordReset() {
        user.setStatus(null);
        assertResetNotEligible();
    }

    @Test
    void lockedActiveUserCannotRequestOrUsePasswordReset() {
        user.setLocked(true);
        assertResetNotEligible();
    }

    @Test
    void unknownEmailCannotRequestOrUseOtp() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> userService.forgotPassword(EMAIL));
        assertThrows(IllegalArgumentException.class, () -> userService.verifyRegister(EMAIL, OTP));
        assertThrows(IllegalArgumentException.class,
                () -> userService.resetPassword(EMAIL, OTP, NEW_PASSWORD, NEW_PASSWORD));

        assertNoWriteOrEmail();
        verifyNoInteractions(passwordEncoder);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void successfulOtpIsClearedAndCannotBeReusedSequentially(OtpPurpose purpose) {
        prepareOtp(purpose);
        stubReservation();
        stubConsumption(purpose);
        when(passwordEncoder.matches(OTP, "otp-hash")).thenReturn(true);
        if (purpose == OtpPurpose.RESET_PASSWORD) {
            when(passwordEncoder.encode(NEW_PASSWORD)).thenReturn("new-password-hash");
        }

        consumeOtp(purpose);

        assertNull(user.getOtp());
        assertNull(user.getOtpExpiredAt());
        assertNull(user.getOtpPurpose());
        assertNotNull(user.getUpdatedAt());
        assertEquals(UserStatus.ACTIVE, user.getStatus());
        assertEquals(purpose == OtpPurpose.RESET_PASSWORD ? "new-password-hash" : "old-password-hash",
                user.getPassword());
        assertThrows(IllegalArgumentException.class, () -> consumeOtp(purpose));
        verify(userRepository, times(1)).consumeOtp(eq(user), eq(purpose), nullable(String.class), eq(NOW));
        verify(userRepository, never()).save(any(User.class));
        verifyNoInteractions(resendService);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void missingOtpHashIsRejectedWithoutMatchingOrSaving(OtpPurpose purpose) {
        prepareOtp(purpose);
        user.setOtp(null);
        assertRejectedOtp(purpose, "OTP không tồn tại");
        verifyNoInteractions(passwordEncoder);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void missingOtpExpiryIsRejectedWithoutMatchingOrSaving(OtpPurpose purpose) {
        prepareOtp(purpose);
        user.setOtpExpiredAt(null);
        assertRejectedOtp(purpose, "OTP không tồn tại");
        verifyNoInteractions(passwordEncoder);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void legacyOtpWithoutPurposeIsRejected(OtpPurpose purpose) {
        prepareOtp(purpose);
        user.setOtpPurpose(null);
        assertRejectedOtp(purpose, "OTP không đúng mục đích");
        verifyNoInteractions(passwordEncoder);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void otpCannotBeUsedForAnotherPurpose(OtpPurpose purpose) {
        prepareOtp(purpose);
        user.setOtpPurpose(purpose == OtpPurpose.REGISTER ? OtpPurpose.RESET_PASSWORD : OtpPurpose.REGISTER);
        assertRejectedOtp(purpose, "OTP không đúng mục đích");
        verifyNoInteractions(passwordEncoder);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void expiredOtpIsRejectedBeforeMatching(OtpPurpose purpose) {
        prepareOtp(purpose);
        user.setOtpExpiredAt(NOW.minusSeconds(1));
        assertRejectedOtp(purpose, "OTP đã hết hạn");
        verifyNoInteractions(passwordEncoder);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void otpAtItsExpiryTimeIsNotAccepted(OtpPurpose purpose) {
        prepareOtp(purpose);
        user.setOtpExpiredAt(NOW);
        assertRejectedOtp(purpose, "OTP đã hết hạn");
        verifyNoInteractions(passwordEncoder);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void wrongOtpDoesNotChangeUser(OtpPurpose purpose) {
        prepareOtp(purpose);
        stubReservation();
        assertRejectedOtp(purpose, "OTP không đúng");
        assertEquals("otp-hash", user.getOtp());
        assertEquals(purpose, user.getOtpPurpose());
        assertEquals("old-password-hash", user.getPassword());
        assertNull(user.getUpdatedAt());
        assertEquals(1, user.getOtpVerificationAttempts());
    }

    @ParameterizedTest
    @EnumSource(value = UserStatus.class, names = "PENDING_VERIFICATION", mode = EnumSource.Mode.EXCLUDE)
    void registrationOtpCannotActivateANonPendingUser(UserStatus status) {
        user.setStatus(status);
        user.setOtpPurpose(OtpPurpose.REGISTER);
        findUser();

        assertThrows(IllegalArgumentException.class, () -> userService.verifyRegister(EMAIL, OTP));

        assertEquals(status, user.getStatus());
        assertNoWriteOrEmail();
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void mismatchedResetPasswordsDoNotConsumeAValidOtp() {

        assertThrows(IllegalArgumentException.class,
                () -> userService.resetPassword(EMAIL, OTP, NEW_PASSWORD, "different-password"));

        assertEquals("old-password-hash", user.getPassword());
        assertEquals("otp-hash", user.getOtp());
        assertEquals(OtpPurpose.RESET_PASSWORD, user.getOtpPurpose());
        verify(passwordEncoder, never()).encode(anyString());
        assertNoWriteOrEmail();
        verifyNoInteractions(userRepository, passwordEncoder);
    }

    private void assertResetNotEligible() {
        findUser();
        assertThrows(IllegalArgumentException.class, () -> userService.forgotPassword(EMAIL));
        assertThrows(IllegalArgumentException.class,
                () -> userService.resetPassword(EMAIL, OTP, NEW_PASSWORD, NEW_PASSWORD));
        assertEquals("otp-hash", user.getOtp());
        assertEquals("old-password-hash", user.getPassword());
        assertNoWriteOrEmail();
        verifyNoInteractions(passwordEncoder);
    }

    private void prepareOtp(OtpPurpose purpose) {
        user.setStatus(purpose == OtpPurpose.REGISTER ? UserStatus.PENDING_VERIFICATION : UserStatus.ACTIVE);
        user.setOtpPurpose(purpose);
        findUser();
    }

    private void consumeOtp(OtpPurpose purpose) {
        if (purpose == OtpPurpose.REGISTER) {
            userService.verifyRegister(EMAIL, OTP);
        } else {
            userService.resetPassword(EMAIL, OTP, NEW_PASSWORD, NEW_PASSWORD);
        }
    }

    private void assertRejectedOtp(OtpPurpose purpose, String message) {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> consumeOtp(purpose));
        assertEquals(message, exception.getMessage());
        assertNoWriteOrEmail();
    }

    private void findUser() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
    }

    private void stubEncoding() {
        when(passwordEncoder.encode(anyString())).thenAnswer(invocation -> "encoded:" + invocation.getArgument(0));
    }

    private void stubRegistrationSave() {
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId("registered-user-id");
            return saved;
        });
    }

    private void stubIssue() {
        when(userRepository.replaceOtp(eq(user), anyString(), any(OtpPurpose.class), eq(NOW), eq(NOW), eq(1)))
                .thenAnswer(invocation -> {
                    user.setOtp(invocation.getArgument(1));
                    user.setOtpPurpose(invocation.getArgument(2));
                    user.setOtpExpiredAt(NOW.plusMinutes(5));
                    user.setOtpLastSentAt(NOW);
                    user.setOtpSendWindowStartedAt(NOW);
                    user.setOtpSendCount(1);
                    return user;
                });
    }

    private void stubReservation() {
        when(userRepository.reserveOtpAttempt(eq(user), any(OtpPurpose.class), eq(NOW), eq(5)))
                .thenAnswer(invocation -> {
                    user.setOtpVerificationAttempts(user.getOtpVerificationAttempts() + 1);
                    return user;
                });
    }

    private void stubConsumption(OtpPurpose purpose) {
        when(userRepository.consumeOtp(eq(user), eq(purpose), nullable(String.class), eq(NOW)))
                .thenAnswer(invocation -> {
                    if (purpose == OtpPurpose.RESET_PASSWORD) {
                        user.setPassword(invocation.getArgument(2));
                    }
                    user.setStatus(UserStatus.ACTIVE);
                    user.setOtp(null);
                    user.setOtpPurpose(null);
                    user.setOtpExpiredAt(null);
                    user.setUpdatedAt(NOW);
                    return user;
                });
    }

    private void assertNoWriteOrEmail() {
        verify(userRepository, never()).save(any(User.class));
        verify(userRepository, never()).replaceOtp(any(), anyString(), any(), any(), any(), anyInt());
        verify(userRepository, never()).consumeOtp(any(), any(), nullable(String.class), any());
        verifyNoInteractions(resendService);
    }

    private void assertFiveMinuteExpiry(User savedUser, LocalDateTime before, LocalDateTime after) {
        assertFalse(savedUser.getOtpExpiredAt().isBefore(before.plusMinutes(5)));
        assertFalse(savedUser.getOtpExpiredAt().isAfter(after.plusMinutes(5)));
    }

    private RegisterRequest registerRequest() {
        return RegisterRequest.builder().email(EMAIL).password("password").confirmPassword("password")
                .fullName("Người dùng").build();
    }
}
