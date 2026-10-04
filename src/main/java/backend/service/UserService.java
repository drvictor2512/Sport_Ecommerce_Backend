package backend.service;

import backend.dto.user.RegisterRequest;
import backend.dto.user.UpdateProfileRequest;
import backend.dto.user.UserDTO;
import backend.model.User;
import backend.model.UserStatus;
import backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.BadCredentialsException;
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
    private MediaService mediaService;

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
        if (user.isLocked() || user.getStatus() != UserStatus.ACTIVE) throw invalidAccount();
        String previousAvatarPublicId = user.getAvatarPublicId();

        user.setFullName(request.getFullName());
        user.setPhone(request.getPhone());
        user.setAddress(request.getAddress());

        boolean updateAvatar = request.getAvatar() != null && !request.getAvatar().isEmpty();
        String newPublicId = null;
        if (updateAvatar) {
            var uploaded = mediaService.uploadImages(java.util.List.of(request.getAvatar())).getFirst();
            user.setAvatar(uploaded.url());
            user.setAvatarPublicId(uploaded.publicId());
            newPublicId = uploaded.publicId();
        }

        user.setUpdatedAt(LocalDateTime.now(java.time.ZoneOffset.UTC));

        User savedUser;
        try { savedUser = userRepository.updateProfileFields(user, updateAvatar, previousAvatarPublicId); }
        catch (RuntimeException e) {
            if (newPublicId != null) mediaService.queue(java.util.List.of(newPublicId), "PROFILE_SAVE_FAILED");
            throw e;
        }
        if (savedUser == null) {
            if (newPublicId != null) mediaService.queue(java.util.List.of(newPublicId), "PROFILE_SAVE_FAILED");
            throw new backend.exception.ResourceConflictException("Tài khoản hoặc ảnh đã thay đổi. Vui lòng tải lại");
        }
        if (newPublicId != null && previousAvatarPublicId != null)
            mediaService.queue(java.util.List.of(previousAvatarPublicId), "AVATAR_REPLACED");

        return convertToDTO(savedUser);
    }

    public UserDTO getUserById(String userId) {
        // This lookup serves the authenticated account, not an arbitrary admin user lookup.
        if (userId == null || userId.isBlank()) {
            throw invalidAccount();
        }
        User user = userRepository.findById(userId).orElseThrow(this::invalidAccount);
        if (user.isLocked() || user.getStatus() != UserStatus.ACTIVE) {
            throw invalidAccount();
        }
        return convertToDTO(user);
    }

    private BadCredentialsException invalidAccount() {
        return new BadCredentialsException("Tài khoản không còn hợp lệ. Vui lòng đăng nhập lại");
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

        if (!userRepository.changePasswordIfUnchanged(user, passwordEncoder.encode(newPassword), LocalDateTime.now(java.time.ZoneOffset.UTC))) {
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
        return backend.mapper.UserMapper.toDTO(user);
    }
}
