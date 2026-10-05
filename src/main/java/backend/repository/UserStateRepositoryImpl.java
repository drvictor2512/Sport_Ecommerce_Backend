package backend.repository;

import backend.model.OtpPurpose;
import backend.model.User;
import backend.model.UserStatus;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.LocalDateTime;

public class UserStateRepositoryImpl implements UserStateRepository {
    private final MongoTemplate mongoTemplate;

    public UserStateRepositoryImpl(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public User replaceOtp(User expected, String otpHash, OtpPurpose purpose, LocalDateTime now,
                           LocalDateTime windowStartedAt, int sendCount) {
        Criteria criteria = eligible(expected, purpose)
                .and("otp").is(expected.getOtp())
                .and("otpExpiredAt").is(expected.getOtpExpiredAt())
                .and("otpPurpose").is(expected.getOtpPurpose())
                .and("otpLastSentAt").is(expected.getOtpLastSentAt())
                .and("otpSendWindowStartedAt").is(expected.getOtpSendWindowStartedAt());
        criteria.andOperator(countEqualsOrMissing("otpSendCount", expected.getOtpSendCount()));
        Update update = new Update().set("otp", otpHash).set("otpPurpose", purpose)
                .set("otpExpiredAt", now.plusMinutes(5)).set("otpLastSentAt", now)
                .set("otpSendWindowStartedAt", windowStartedAt).set("otpSendCount", sendCount)
                .set("otpVerificationAttempts", 0).set("updatedAt", now);
        return modify(criteria, update);
    }

    @Override
    public User reserveOtpAttempt(User expected, OtpPurpose purpose, LocalDateTime now, int maxAttempts) {
        Criteria criteria = currentOtp(expected, purpose, now).andOperator(new Criteria().orOperator(
                Criteria.where("otpVerificationAttempts").lt(maxAttempts),
                Criteria.where("otpVerificationAttempts").exists(false)));
        return modify(criteria, new Update().inc("otpVerificationAttempts", 1));
    }

    @Override
    public User consumeOtp(User expected, OtpPurpose purpose, String newPasswordHash, LocalDateTime now) {
        Update update = clearedOtp().set("updatedAt", now);
        if (purpose == OtpPurpose.REGISTER) {
            update.set("status", UserStatus.ACTIVE);
        } else {
            update.set("password", newPasswordHash).inc("tokenVersion", 1);
        }
        return modify(currentOtp(expected, purpose, now), update);
    }

    @Override
    public void invalidateOtp(User expected) {
        // A delayed failure must never clear a newer OTP.
        Criteria criteria = Criteria.where("_id").is(expected.getId()).and("otp").is(expected.getOtp())
                .and("otpPurpose").is(expected.getOtpPurpose())
                .and("otpLastSentAt").is(expected.getOtpLastSentAt());
        mongoTemplate.updateFirst(Query.query(criteria), clearedOtp(), User.class);
    }

    @Override
    public User updateLoginMetadata(User expected, LocalDateTime now) {
        return modify(eligible(expected, OtpPurpose.RESET_PASSWORD),
                new Update().set("lastLogin", now).set("failedLoginAttempts", 0));
    }

    @Override
    public User updateProfileFields(User profile, boolean updateAvatar, String expectedAvatarPublicId) {
        Update update = new Update().set("fullName", profile.getFullName()).set("phone", profile.getPhone())
                .set("address", profile.getAddress()).set("updatedAt", profile.getUpdatedAt());
        if (updateAvatar) {
            update.set("avatar", profile.getAvatar()).set("avatarPublicId", profile.getAvatarPublicId());
        }
        Criteria criteria = Criteria.where("_id").is(profile.getId()).and("status").is(UserStatus.ACTIVE)
                .and("locked").ne(true);
        if (updateAvatar) criteria.and("avatarPublicId").is(expectedAvatarPublicId);
        return modify(criteria, update);
    }

    @Override
    public boolean changePasswordIfUnchanged(User expected, String newPasswordHash, LocalDateTime now) {
        return modify(eligible(expected, OtpPurpose.RESET_PASSWORD),
                clearedOtp().set("password", newPasswordHash).inc("tokenVersion", 1).set("updatedAt", now)) != null;
    }

    @Override
    public boolean revokeTokens(String userId, LocalDateTime now) {
        return modify(Criteria.where("_id").is(userId).and("status").is(UserStatus.ACTIVE).and("locked").ne(true),
                new Update().inc("tokenVersion", 1).set("updatedAt", now)) != null;
    }

    @Override
    public User updateAccessIfUnchanged(User expected, backend.model.UserEnum role, boolean locked, LocalDateTime now) {
        return updateAccess(mongoTemplate, expected, role, locked, now);
    }

    /** Reuse the exact access CAS in a session-bound transaction, without saving a full User snapshot. */
    public static User updateAccess(MongoOperations ops, User expected, backend.model.UserEnum role, boolean locked, LocalDateTime now) {
        Criteria criteria = Criteria.where("_id").is(expected.getId()).and("tokenVersion").is(expected.getTokenVersion())
                .and("role").is(expected.getRole()).and("status").is(expected.getStatus());
        if (expected.isLocked()) criteria.and("locked").is(true);
        else criteria.and("locked").ne(true);
        return ops.findAndModify(Query.query(criteria), new Update().unset("otp").unset("otpExpiredAt").unset("otpPurpose")
                .set("otpVerificationAttempts", 0).set("role", role).set("locked", locked).unset("lockedUntil")
                .inc("tokenVersion", 1).set("updatedAt", now), FindAndModifyOptions.options().returnNew(true), User.class);
    }

    private Criteria eligible(User expected, OtpPurpose purpose) {
        Criteria criteria = Criteria.where("_id").is(expected.getId()).and("locked").ne(true)
                .and("status").is(purpose == OtpPurpose.REGISTER
                        ? UserStatus.PENDING_VERIFICATION : UserStatus.ACTIVE);
        if (purpose == OtpPurpose.RESET_PASSWORD) {
            criteria.and("password").is(expected.getPassword());
        }
        if (expected.getTokenVersion() == 0) criteria.and("tokenVersion").in(0L, null);
        else criteria.and("tokenVersion").is(expected.getTokenVersion());
        return criteria;
    }

    private Criteria currentOtp(User expected, OtpPurpose purpose, LocalDateTime now) {
        return eligible(expected, purpose).and("otp").is(expected.getOtp()).and("otpPurpose").is(purpose)
                .and("otpExpiredAt").gt(now);
    }

    private Criteria countEqualsOrMissing(String field, int expected) {
        if (expected == 0) {
            return new Criteria().orOperator(Criteria.where(field).is(0), Criteria.where(field).exists(false));
        }
        return Criteria.where(field).is(expected);
    }

    private Update clearedOtp() {
        // Preserve send cooldown/window limits even after success or delivery failure.
        return new Update().unset("otp").unset("otpExpiredAt").unset("otpPurpose")
                .set("otpVerificationAttempts", 0);
    }

    private User modify(Criteria criteria, Update update) {
        return mongoTemplate.findAndModify(Query.query(criteria), update,
                FindAndModifyOptions.options().returnNew(true), User.class);
    }
}
