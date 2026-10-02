package backend.service;

import backend.dto.user.RegisterRequest;
import backend.dto.user.UpdateProfileRequest;
import backend.dto.user.UserDTO;
import backend.model.OtpPurpose;
import backend.model.User;
import backend.model.UserEnum;
import backend.model.UserStatus;
import backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Locale;

@Service
public class UserService {
    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private ResendService resendService;
    @Autowired
    private CloudinaryService cloudinaryService;

    public void register(RegisterRequest request) {

        if (userRepository.existsByEmail(request.getEmail())) {
            throw new IllegalArgumentException("Email đã được sử dụng");
        }

        if (!request.getPassword().equals(request.getConfirmPassword())) {
            throw new IllegalArgumentException("Mật khẩu xác nhận không khớp");
        }

        String otp = generateOtp();

        User user = User.builder()
                .email(request.getEmail())
                .password(passwordEncoder.encode(request.getPassword()))
                .fullName(request.getFullName())
                .phone(request.getPhone())
                .address(request.getAddress())
                .status(UserStatus.PENDING_VERIFICATION)
                .otp(passwordEncoder.encode(otp))
                .role(UserEnum.USER)
                .otpExpiredAt(LocalDateTime.now().plusMinutes(5))
                .otpPurpose(OtpPurpose.REGISTER)
                .build();

        userRepository.save(user);

        resendService.sendRegistrationOtpEmail(user.getEmail(), otp);
    }
    public void verifyRegister(String email, String otp) {

        User user = userRepository.findByEmail(email)
                .orElseThrow(() ->
                        new IllegalArgumentException("Email không tồn tại")
                );

        if (user.getStatus() != UserStatus.PENDING_VERIFICATION) {
            throw new IllegalArgumentException("Tài khoản đã được xác thực");
        }

        validateOtp(user, otp, OtpPurpose.REGISTER);

        user.setStatus(UserStatus.ACTIVE);
        clearOtp(user);
        user.setUpdatedAt(LocalDateTime.now());

        userRepository.save(user);
    }
    public UserDTO updateProfile(String userId, UpdateProfileRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Không tìm thấy người dùng"
                        )
                );

        user.setFullName(request.getFullName());
        user.setPhone(request.getPhone());
        user.setAddress(request.getAddress());

        if (request.getAvatar() != null && !request.getAvatar().isEmpty()) {
            String avatarUrl = cloudinaryService.uploadImage(request.getAvatar());
            user.setAvatar(avatarUrl);
        }

        user.setUpdatedAt(LocalDateTime.now());

        User savedUser = userRepository.save(user);

        return convertToDTO(savedUser);
    }

    public void changePassword(String userId, String oldPassword, String newPassword) {

    }

    public UserDTO getUserById(String userId) {
        return null;
    }

    public void changePassword(String userId, String oldPassword, String newPassword, String confirmPassword) {

        User user = userRepository.findById(userId).orElseThrow(() -> new IllegalArgumentException("Không tìm thấy người dùng"));

        if (!passwordEncoder.matches(oldPassword, user.getPassword())) {
            throw new IllegalArgumentException(
                    "Mật khẩu cũ không đúng"
            );
        }

        if (!newPassword.equals(confirmPassword)) {
            throw new IllegalArgumentException(
                    "Mật khẩu xác nhận không khớp"
            );
        }

        if (passwordEncoder.matches(
                newPassword,
                user.getPassword()
        )) {
            throw new IllegalArgumentException(
                    "Mật khẩu mới phải khác mật khẩu cũ"
            );
        }

        user.setPassword(passwordEncoder.encode(newPassword));

        user.setUpdatedAt(LocalDateTime.now());

        userRepository.save(user);
    }
    public void forgotPassword(String email) {

        User user = userRepository.findByEmail(email)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Email không tồn tại"
                        )
                );

        requirePasswordResetEligible(user);

        String otp = generateOtp();

        user.setOtp(passwordEncoder.encode(otp));
        user.setOtpExpiredAt(
                LocalDateTime.now().plusMinutes(5)
        );
        user.setOtpPurpose(OtpPurpose.RESET_PASSWORD);

        userRepository.save(user);

        resendService.sendPasswordResetOtpEmail(user.getEmail(), otp);
    }
    public void resetPassword(String email, String otp, String newPassword, String confirmPassword) {

        User user = userRepository.findByEmail(email)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Email không tồn tại"
                        )
                );

        requirePasswordResetEligible(user);
        validateOtp(user, otp, OtpPurpose.RESET_PASSWORD);

        if (!newPassword.equals(confirmPassword)) {
            throw new IllegalArgumentException(
                    "Mật khẩu xác nhận không khớp"
            );
        }

        user.setPassword(passwordEncoder.encode(newPassword));

        clearOtp(user);
        user.setUpdatedAt(LocalDateTime.now());

        userRepository.save(user);
    }

    private String generateOtp() {
        return String.format(Locale.ROOT, "%06d", secureRandom.nextInt(1_000_000));
    }

    private void validateOtp(User user, String otp, OtpPurpose expectedPurpose) {
        if (user.getOtp() == null || user.getOtpExpiredAt() == null) {
            throw new IllegalArgumentException("OTP không tồn tại");
        }
        // Reject old untagged OTPs rather than guessing their purpose.
        if (user.getOtpPurpose() != expectedPurpose) {
            throw new IllegalArgumentException("OTP không đúng mục đích");
        }
        if (!LocalDateTime.now().isBefore(user.getOtpExpiredAt())) {
            throw new IllegalArgumentException("OTP đã hết hạn");
        }
        if (!passwordEncoder.matches(otp, user.getOtp())) {
            throw new IllegalArgumentException("OTP không đúng");
        }
    }

    private void clearOtp(User user) {
        user.setOtp(null);
        user.setOtpExpiredAt(null);
        user.setOtpPurpose(null);
    }

    private void requirePasswordResetEligible(User user) {
        if (user.getStatus() == UserStatus.PENDING_VERIFICATION) {
            throw new IllegalArgumentException("Vui lòng xác thực email trước khi đặt lại mật khẩu");
        }
        if (user.getStatus() != UserStatus.ACTIVE || user.isLocked()) {
            throw new IllegalArgumentException("Tài khoản không được phép đặt lại mật khẩu");
        }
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
