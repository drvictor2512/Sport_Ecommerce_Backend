package backend.service;

import backend.dto.user.RegisterRequest;
import backend.exception.OtpDeliveryException;
import backend.exception.OtpRateLimitException;
import backend.model.OtpPurpose;
import backend.model.User;
import backend.model.UserEnum;
import backend.model.UserStatus;
import backend.repository.UserRepository;
import backend.util.AccountText;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;

@Service
public class OtpService {
    static final int SEND_COOLDOWN_SECONDS = 60;
    static final int MAX_SENDS_PER_HOUR = 5;
    static final int MAX_VERIFICATION_ATTEMPTS = 5;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ResendService resendService;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    public OtpService(UserRepository userRepository, PasswordEncoder passwordEncoder, ResendService resendService) {
        this(userRepository, passwordEncoder, resendService, Clock.systemUTC());
    }

    OtpService(UserRepository userRepository, PasswordEncoder passwordEncoder, ResendService resendService, Clock clock) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.resendService = resendService;
        this.clock = clock;
    }

    public void register(RegisterRequest request) {
        String email = AccountText.emailKey(request.getEmail());
        if (userRepository.existsByEmail(email)) {
            throw new IllegalArgumentException("Email đã được sử dụng");
        }
        if (!request.getPassword().equals(request.getConfirmPassword())) {
            throw new IllegalArgumentException("Mật khẩu xác nhận không khớp");
        }
        LocalDateTime now = now();
        String otp = generateOtp();
        User user = User.builder().email(email).emailKey(email).password(passwordEncoder.encode(request.getPassword()))
                .fullName(request.getFullName()).phone(request.getPhone()).address(request.getAddress())
                .status(UserStatus.PENDING_VERIFICATION).role(UserEnum.USER)
                .otp(passwordEncoder.encode(otp)).otpPurpose(OtpPurpose.REGISTER).otpExpiredAt(now.plusMinutes(5))
                .otpLastSentAt(now).otpSendWindowStartedAt(now).otpSendCount(1)
                .createdAt(now).updatedAt(now).build();
        User saved = userRepository.save(user);
        sendEmail(saved, otp, OtpPurpose.REGISTER);
    }

    public void resendRegister(String email) {
        issueOtp(email, OtpPurpose.REGISTER);
    }

    public void forgotPassword(String email) {
        issueOtp(email, OtpPurpose.RESET_PASSWORD);
    }

    public void verifyRegister(String email, String otp) {
        verifyAndConsume(email, otp, OtpPurpose.REGISTER, null);
    }

    public void resetPassword(String email, String otp, String newPassword, String confirmPassword) {
        if (!newPassword.equals(confirmPassword)) {
            throw new IllegalArgumentException("Mật khẩu xác nhận không khớp");
        }
        verifyAndConsume(email, otp, OtpPurpose.RESET_PASSWORD, newPassword);
    }

    private void issueOtp(String email, OtpPurpose purpose) {
        User user = findUser(email);
        requireEligible(user, purpose);
        LocalDateTime now = now();
        LocalDateTime allowedAt = nextSendAt(user, now);
        if (now.isBefore(allowedAt)) {
            throw new OtpRateLimitException("Đã vượt giới hạn gửi OTP. Vui lòng chờ rồi thử lại", secondsUntil(allowedAt));
        }
        boolean newWindow = user.getOtpSendWindowStartedAt() == null
                || !now.isBefore(user.getOtpSendWindowStartedAt().plusHours(1));
        String otp = generateOtp();
        User issued = userRepository.replaceOtp(user, passwordEncoder.encode(otp), purpose, now,
                newWindow ? now : user.getOtpSendWindowStartedAt(), newWindow ? 1 : user.getOtpSendCount() + 1);
        if (issued == null) {
            throw changedOtp();
        }
        sendEmail(issued, otp, purpose);
    }

    private void verifyAndConsume(String email, String otp, OtpPurpose purpose, String newPassword) {
        User user = findUser(email);
        requireEligible(user, purpose);
        validateOtpState(user, purpose);
        User reserved = userRepository.reserveOtpAttempt(user, purpose, now(), MAX_VERIFICATION_ATTEMPTS);
        if (reserved == null) {
            // Re-read to distinguish the exhausted budget from a concurrent resend/consume.
            User current = findUser(email);
            if (user.getOtp().equals(current.getOtp())
                    && current.getOtpVerificationAttempts() >= MAX_VERIFICATION_ATTEMPTS) {
                throw exhaustedOtp(current);
            }
            throw changedOtp();
        }
        if (!passwordEncoder.matches(otp, reserved.getOtp())) {
            if (reserved.getOtpVerificationAttempts() >= MAX_VERIFICATION_ATTEMPTS) {
                throw exhaustedOtp(reserved);
            }
            throw new IllegalArgumentException("OTP không đúng");
        }
        String passwordHash = purpose == OtpPurpose.RESET_PASSWORD ? passwordEncoder.encode(newPassword) : null;
        if (userRepository.consumeOtp(reserved, purpose, passwordHash, now()) == null) {
            throw changedOtp();
        }
    }

    private void validateOtpState(User user, OtpPurpose purpose) {
        if (user.getOtp() == null || user.getOtpExpiredAt() == null) {
            throw new IllegalArgumentException("OTP không tồn tại");
        }
        if (user.getOtpPurpose() != purpose) {
            throw new IllegalArgumentException("OTP không đúng mục đích");
        }
        if (!now().isBefore(user.getOtpExpiredAt())) {
            throw new IllegalArgumentException("OTP đã hết hạn");
        }
        if (user.getOtpVerificationAttempts() >= MAX_VERIFICATION_ATTEMPTS) {
            throw exhaustedOtp(user);
        }
    }

    private void requireEligible(User user, OtpPurpose purpose) {
        if (purpose == OtpPurpose.REGISTER) {
            if (user.getStatus() != UserStatus.PENDING_VERIFICATION || user.isLocked()) {
                throw new IllegalArgumentException("Tài khoản không ở trạng thái chờ xác thực hoặc đang bị khóa");
            }
        } else if (user.getStatus() != UserStatus.ACTIVE || user.isLocked()) {
            throw new IllegalArgumentException("Tài khoản chưa xác thực, không hoạt động hoặc đang bị khóa");
        }
    }

    private void sendEmail(User issued, String otp, OtpPurpose purpose) {
        try {
            if (purpose == OtpPurpose.REGISTER) {
                resendService.sendRegistrationOtpEmail(issued.getEmail(), otp);
            } else {
                resendService.sendPasswordResetOtpEmail(issued.getEmail(), otp);
            }
        } catch (RestClientException exception) {
            userRepository.invalidateOtp(issued);
            throw new OtpDeliveryException(secondsUntil(nextSendAt(issued, now())), exception);
        }
    }

    private LocalDateTime nextSendAt(User user, LocalDateTime now) {
        LocalDateTime allowedAt = now;
        if (user.getOtpLastSentAt() != null && user.getOtpLastSentAt().plusSeconds(SEND_COOLDOWN_SECONDS).isAfter(allowedAt)) {
            allowedAt = user.getOtpLastSentAt().plusSeconds(SEND_COOLDOWN_SECONDS);
        }
        if (user.getOtpSendWindowStartedAt() != null && user.getOtpSendCount() >= MAX_SENDS_PER_HOUR
                && user.getOtpSendWindowStartedAt().plusHours(1).isAfter(allowedAt)) {
            allowedAt = user.getOtpSendWindowStartedAt().plusHours(1);
        }
        return allowedAt;
    }

    private OtpRateLimitException exhaustedOtp(User user) {
        return new OtpRateLimitException("OTP đã hết lượt thử. Vui lòng yêu cầu mã mới",
                secondsUntil(nextSendAt(user, now())));
    }

    private long secondsUntil(LocalDateTime allowedAt) {
        long millis = Duration.between(now(), allowedAt).toMillis();
        return Math.max(1, (millis + 999) / 1000);
    }

    private String generateOtp() {
        return String.format(Locale.ROOT, "%06d", secureRandom.nextInt(1_000_000));
    }

    private User findUser(String email) {
        return userRepository.findByEmail(AccountText.emailKey(email)).orElseThrow(() -> new IllegalArgumentException("Email không tồn tại"));
    }

    private IllegalArgumentException changedOtp() {
        return new IllegalArgumentException("OTP hoặc tài khoản đã thay đổi. Vui lòng kiểm tra lại hoặc yêu cầu mã mới");
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
