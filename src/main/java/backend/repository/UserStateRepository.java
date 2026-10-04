package backend.repository;

import backend.model.OtpPurpose;
import backend.model.User;

import java.time.LocalDateTime;

public interface UserStateRepository {
    User replaceOtp(User expected, String otpHash, OtpPurpose purpose, LocalDateTime now,
                    LocalDateTime windowStartedAt, int sendCount);

    User reserveOtpAttempt(User expected, OtpPurpose purpose, LocalDateTime now, int maxAttempts);

    User consumeOtp(User expected, OtpPurpose purpose, String newPasswordHash, LocalDateTime now);

    void invalidateOtp(User expected);

    User updateLoginMetadata(User expected, LocalDateTime now);

    User updateProfileFields(User profile, boolean updateAvatar, String expectedAvatarPublicId);

    boolean changePasswordIfUnchanged(User expected, String newPasswordHash, LocalDateTime now);

    boolean revokeTokens(String userId, LocalDateTime now);
    User updateAccessIfUnchanged(User expected, backend.model.UserEnum role, boolean locked, LocalDateTime now);
}
