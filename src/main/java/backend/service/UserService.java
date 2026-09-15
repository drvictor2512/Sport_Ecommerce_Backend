package backend.service;

import backend.dto.user.RegisterRequest;
import backend.dto.user.UpdateProfileRequest;
import backend.dto.user.UserDTO;
import backend.model.User;
import backend.model.UserEnum;
import backend.model.UserStatus;
import backend.repository.UserRepository;

import jakarta.inject.Inject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;

@Service
public class UserService {
    @Inject
    private UserRepository userRepository;
    @Inject
    private PasswordEncoder passwordEncoder;
    @Inject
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

        String otp = String.format("%06d", new SecureRandom().nextInt(1_000_000));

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
                .build();

        userRepository.save(user);

        resendService.sendOtpEmail(user.getEmail(), otp);
    }
    public void verifyRegister(String email, String otp) {

        User user = userRepository.findByEmail(email)
                .orElseThrow(() ->
                        new IllegalArgumentException("Email không tồn tại")
                );

        if (user.getStatus() != UserStatus.PENDING_VERIFICATION) {
            throw new IllegalArgumentException("Tài khoản đã được xác thực");
        }

        if (user.getOtpExpiredAt() == null ||
                LocalDateTime.now().isAfter(user.getOtpExpiredAt())) {
            throw new IllegalArgumentException("OTP đã hết hạn");
        }

        if (!passwordEncoder.matches(otp, user.getOtp())) {
            throw new IllegalArgumentException("OTP không đúng");
        }

        user.setStatus(UserStatus.ACTIVE);
        user.setOtp(null);
        user.setOtpExpiredAt(null);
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

        String otp = String.format(
                "%06d",
                new java.util.Random().nextInt(1000000)
        );

        user.setOtp(passwordEncoder.encode(otp));
        user.setOtpExpiredAt(
                LocalDateTime.now().plusMinutes(5)
        );

        userRepository.save(user);

        resendService.sendOtpEmail(email, otp);
    }
    public void resetPassword(String email, String otp, String newPassword, String confirmPassword) {

        User user = userRepository.findByEmail(email)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Email không tồn tại"
                        )
                );

        if (user.getOtp() == null ||
                user.getOtpExpiredAt() == null) {

            throw new IllegalArgumentException(
                    "OTP không tồn tại"
            );
        }

        if (LocalDateTime.now()
                .isAfter(user.getOtpExpiredAt())) {

            throw new IllegalArgumentException(
                    "OTP đã hết hạn"
            );
        }

        if (!passwordEncoder.matches(
                otp,
                user.getOtp()
        )) {
            throw new IllegalArgumentException(
                    "OTP không đúng"
            );
        }

        if (!newPassword.equals(confirmPassword)) {
            throw new IllegalArgumentException(
                    "Mật khẩu xác nhận không khớp"
            );
        }

        user.setPassword(passwordEncoder.encode(newPassword));

        user.setOtp(null);
        user.setOtpExpiredAt(null);
        user.setUpdatedAt(LocalDateTime.now());

        userRepository.save(user);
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