package backend.service;

import backend.dto.user.RegisterRequest;
import backend.dto.user.UpdateProfileRequest;
import backend.dto.user.UserDTO;
import backend.model.User;
import backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
public class UserService {
    @Autowired
    private OtpService otpService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private CloudinaryService cloudinaryService;

    public void register(RegisterRequest request) {
        otpService.register(request);
    }
    public void verifyRegister(String email, String otp) {
        otpService.verifyRegister(email, otp);
    }

    public void resendRegister(String email) {
        otpService.resendRegister(email);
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

        boolean updateAvatar = request.getAvatar() != null && !request.getAvatar().isEmpty();
        if (updateAvatar) {
            String avatarUrl = cloudinaryService.uploadImage(request.getAvatar());
            user.setAvatar(avatarUrl);
        }

        user.setUpdatedAt(LocalDateTime.now());

        User savedUser = userRepository.updateProfileFields(user, updateAvatar);
        if (savedUser == null) {
            throw new IllegalArgumentException("Không tìm thấy người dùng");
        }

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

        if (!userRepository.changePasswordIfUnchanged(user, passwordEncoder.encode(newPassword), LocalDateTime.now())) {
            throw new IllegalArgumentException("Tài khoản hoặc mật khẩu đã thay đổi. Vui lòng thử lại");
        }
    }
    public void forgotPassword(String email) {
        otpService.forgotPassword(email);
    }
    public void resetPassword(String email, String otp, String newPassword, String confirmPassword) {
        otpService.resetPassword(email, otp, newPassword, confirmPassword);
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
