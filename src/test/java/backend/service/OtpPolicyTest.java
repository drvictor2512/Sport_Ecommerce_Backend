package backend.service;

import backend.dto.user.RegisterRequest;
import backend.exception.OtpDeliveryException;
import backend.exception.OtpRateLimitException;
import backend.model.OtpPurpose;
import backend.model.User;
import backend.model.UserStatus;
import backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.client.ResourceAccessException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OtpPolicyTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 2, 13, 0);
    @Mock private UserRepository repository;
    @Mock private PasswordEncoder encoder;
    @Mock private ResendService email;
    private OtpService service;
    private User user;

    @BeforeEach
    void setUp() {
        service = new OtpService(repository, encoder, email, Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
        user = User.builder().id("user-id").email("user@example.com").password("password-hash")
                .status(UserStatus.ACTIVE).otp("otp-hash").otpPurpose(OtpPurpose.RESET_PASSWORD)
                .otpExpiredAt(NOW.plusMinutes(5)).build();
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void cooldownBlocksBothSendFlowsBeforeSixtySeconds(OtpPurpose purpose) {
        prepare(purpose);
        user.setOtpLastSentAt(NOW.minusSeconds(59));
        OtpRateLimitException error = assertThrows(OtpRateLimitException.class, () -> send(purpose));
        assertEquals(1, error.getRetryAfterSeconds());
        assertNoIssue();
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void cooldownAllowsSendAtExactlySixtySeconds(OtpPurpose purpose) {
        prepare(purpose);
        user.setOtpLastSentAt(NOW.minusSeconds(60));
        stubIssued(purpose, NOW, 1);
        send(purpose);
        verify(repository).replaceOtp(user, "new-otp-hash", purpose, NOW, NOW, 1);
        verifySent(purpose);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void fifthSendIsAllowedWithinWindow(OtpPurpose purpose) {
        prepare(purpose);
        LocalDateTime start = NOW.minusMinutes(30);
        user.setOtpSendWindowStartedAt(start);
        user.setOtpSendCount(4);
        stubIssued(purpose, start, 5);
        send(purpose);
        verify(repository).replaceOtp(user, "new-otp-hash", purpose, NOW, start, 5);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void sixthSendIsBlockedUntilWindowEnds(OtpPurpose purpose) {
        prepare(purpose);
        user.setOtpSendWindowStartedAt(NOW.minusMinutes(30));
        user.setOtpSendCount(5);
        OtpRateLimitException error = assertThrows(OtpRateLimitException.class, () -> send(purpose));
        assertEquals(1800, error.getRetryAfterSeconds());
        assertNoIssue();
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void windowResetsAtExactlyOneHour(OtpPurpose purpose) {
        prepare(purpose);
        user.setOtpSendWindowStartedAt(NOW.minusHours(1));
        user.setOtpSendCount(5);
        stubIssued(purpose, NOW, 1);
        send(purpose);
        verify(repository).replaceOtp(user, "new-otp-hash", purpose, NOW, NOW, 1);
    }

    @Test
    void legacyPendingAccountCanObtainTaggedRegistrationOtp() {
        prepare(OtpPurpose.REGISTER);
        user.setOtpPurpose(null);
        user.setOtpExpiredAt(null);
        stubIssued(OtpPurpose.REGISTER, NOW, 1);
        service.resendRegister(user.getEmail());
        verify(repository).replaceOtp(user, "new-otp-hash", OtpPurpose.REGISTER, NOW, NOW, 1);
        verifySent(OtpPurpose.REGISTER);
    }

    @ParameterizedTest
    @EnumSource(value = UserStatus.class, names = "PENDING_VERIFICATION", mode = EnumSource.Mode.EXCLUDE)
    void resendDoesNotSendForNonPendingAccounts(UserStatus status) {
        user.setStatus(status);
        when(repository.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        assertThrows(IllegalArgumentException.class, () -> service.resendRegister(user.getEmail()));
        assertNoIssue();
    }

    @Test
    void lockedPendingAccountCannotReceiveOrVerifyOtp() {
        prepare(OtpPurpose.REGISTER);
        user.setLocked(true);
        assertThrows(IllegalArgumentException.class, () -> service.resendRegister(user.getEmail()));
        assertThrows(IllegalArgumentException.class, () -> verifyCode(OtpPurpose.REGISTER));
        assertNoIssue();
        verify(repository, never()).reserveOtpAttempt(any(), any(), any(), anyInt());
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void losingConcurrentIssueDoesNotSendAnEmail(OtpPurpose purpose) {
        prepare(purpose);
        when(encoder.encode(anyString())).thenReturn("new-otp-hash");
        assertThrows(IllegalArgumentException.class, () -> send(purpose));
        verifyNoInteractions(email);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void exhaustedBudgetDoesNotEvenCompareOtp(OtpPurpose purpose) {
        prepare(purpose);
        user.setOtpVerificationAttempts(5);
        assertThrows(OtpRateLimitException.class, () -> verifyCode(purpose));
        verifyNoInteractions(encoder);
        verify(repository, never()).reserveOtpAttempt(any(), any(), any(), anyInt());
        verify(repository, never()).consumeOtp(any(), any(), nullable(String.class), any());
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void fifthWrongAttemptReturns429WithoutConsumingCode(OtpPurpose purpose) {
        prepare(purpose);
        user.setOtpVerificationAttempts(4);
        when(repository.reserveOtpAttempt(user, purpose, NOW, 5)).thenAnswer(invocation -> {
            user.setOtpVerificationAttempts(5);
            return user;
        });
        assertThrows(OtpRateLimitException.class, () -> verifyCode(purpose));
        verify(encoder).matches("012345", "otp-hash");
        verify(repository, never()).consumeOtp(any(), any(), nullable(String.class), any());
        assertEquals("otp-hash", user.getOtp());
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void fifthCorrectAttemptCanStillConsumeCode(OtpPurpose purpose) {
        prepare(purpose);
        user.setOtpVerificationAttempts(4);
        when(repository.reserveOtpAttempt(user, purpose, NOW, 5)).thenAnswer(invocation -> {
            user.setOtpVerificationAttempts(5);
            return user;
        });
        when(encoder.matches("012345", "otp-hash")).thenReturn(true);
        String newHash = null;
        if (purpose == OtpPurpose.RESET_PASSWORD) {
            newHash = "new-password-hash";
            when(encoder.encode("new-password")).thenReturn(newHash);
        }
        when(repository.consumeOtp(user, purpose, newHash, NOW)).thenReturn(user);
        verifyCode(purpose);
        verify(repository).consumeOtp(user, purpose, newHash, NOW);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void failedReservationAfterConcurrentBudgetExhaustionSkipsHashComparison(OtpPurpose purpose) {
        prepare(purpose);
        when(repository.reserveOtpAttempt(user, purpose, NOW, 5)).thenAnswer(invocation -> {
            user.setOtpVerificationAttempts(5);
            return null;
        });
        assertThrows(OtpRateLimitException.class, () -> verifyCode(purpose));
        verifyNoInteractions(encoder);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void changedCodeDuringReservationIsRejectedWithoutHashComparison(OtpPurpose purpose) {
        prepare(purpose);
        User newer = User.builder().id(user.getId()).email(user.getEmail()).otp("newer-code-hash").build();
        when(repository.findByEmail(user.getEmail())).thenReturn(Optional.of(user)).thenReturn(Optional.of(newer));
        assertThrows(IllegalArgumentException.class, () -> verifyCode(purpose));
        verifyNoInteractions(encoder);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void losingConsumptionRaceDoesNotReportSuccess(OtpPurpose purpose) {
        prepare(purpose);
        when(repository.reserveOtpAttempt(user, purpose, NOW, 5)).thenReturn(user);
        when(encoder.matches("012345", "otp-hash")).thenReturn(true);
        if (purpose == OtpPurpose.RESET_PASSWORD) {
            when(encoder.encode("new-password")).thenReturn("new-password-hash");
        }
        assertThrows(IllegalArgumentException.class, () -> verifyCode(purpose));
        verify(repository, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void failedDeliveryInvalidatesOnlyTheIssuedCodeAndReturnsRetryTime(OtpPurpose purpose) {
        prepare(purpose);
        stubIssued(purpose, NOW, 1);
        if (purpose == OtpPurpose.REGISTER) {
            doThrow(new ResourceAccessException("timeout")).when(email).sendRegistrationOtpEmail(anyString(), anyString());
        } else {
            doThrow(new ResourceAccessException("timeout")).when(email).sendPasswordResetOtpEmail(anyString(), anyString());
        }
        OtpDeliveryException error = assertThrows(OtpDeliveryException.class, () -> send(purpose));
        assertEquals(60, error.getRetryAfterSeconds());
        verify(repository).invalidateOtp(user);
        assertEquals(1, user.getOtpSendCount());
    }

    @Test
    void initialRegistrationFailureRetainsPendingAccountWithSendLimits() {
        when(encoder.encode(anyString())).thenReturn("encoded-hash");
        when(repository.save(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId("new-user-id");
            return saved;
        });
        doThrow(new ResourceAccessException("timeout")).when(email).sendRegistrationOtpEmail(anyString(), anyString());
        RegisterRequest request = RegisterRequest.builder().email(user.getEmail()).fullName("User")
                .password("password").confirmPassword("password").build();
        assertThrows(OtpDeliveryException.class, () -> service.register(request));
        verify(repository).invalidateOtp(argThat(saved -> saved.getStatus() == UserStatus.PENDING_VERIFICATION
                && saved.getOtpSendCount() == 1 && NOW.equals(saved.getCreatedAt())));
    }

    private void prepare(OtpPurpose purpose) {
        user.setStatus(purpose == OtpPurpose.REGISTER ? UserStatus.PENDING_VERIFICATION : UserStatus.ACTIVE);
        user.setOtpPurpose(purpose);
        when(repository.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
    }

    private void stubIssued(OtpPurpose purpose, LocalDateTime windowStart, int count) {
        when(encoder.encode(anyString())).thenReturn("new-otp-hash");
        when(repository.replaceOtp(user, "new-otp-hash", purpose, NOW, windowStart, count)).thenAnswer(invocation -> {
            user.setOtp("new-otp-hash");
            user.setOtpPurpose(purpose);
            user.setOtpLastSentAt(NOW);
            user.setOtpSendCount(count);
            return user;
        });
    }

    private void send(OtpPurpose purpose) {
        if (purpose == OtpPurpose.REGISTER) service.resendRegister(user.getEmail());
        else service.forgotPassword(user.getEmail());
    }

    private void verifyCode(OtpPurpose purpose) {
        if (purpose == OtpPurpose.REGISTER) service.verifyRegister(user.getEmail(), "012345");
        else service.resetPassword(user.getEmail(), "012345", "new-password", "new-password");
    }

    private void verifySent(OtpPurpose purpose) {
        if (purpose == OtpPurpose.REGISTER) verify(email).sendRegistrationOtpEmail(eq(user.getEmail()), matches("[0-9]{6}"));
        else verify(email).sendPasswordResetOtpEmail(eq(user.getEmail()), matches("[0-9]{6}"));
    }

    private void assertNoIssue() {
        verifyNoInteractions(encoder, email);
        verify(repository, never()).replaceOtp(any(), anyString(), any(), any(), any(), anyInt());
    }
}
