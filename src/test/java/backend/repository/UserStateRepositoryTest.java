package backend.repository;

import backend.model.OtpPurpose;
import backend.model.User;
import backend.model.UserStatus;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class UserStateRepositoryTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 2, 13, 0);
    @Mock private MongoTemplate mongoTemplate;
    private UserStateRepositoryImpl repository;
    private User user;

    @BeforeEach
    void setUp() {
        repository = new UserStateRepositoryImpl(mongoTemplate);
        user = User.builder().id("user-id").email("user@example.com").password("password-hash")
                .otp("expected-otp-hash").otpPurpose(OtpPurpose.RESET_PASSWORD)
                .otpExpiredAt(NOW.plusMinutes(5)).otpLastSentAt(NOW.minusMinutes(1))
                .otpSendWindowStartedAt(NOW.minusMinutes(30)).otpSendCount(2).build();
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void issueComparesSnapshotAndUpdatesOnlyOtpFields(OtpPurpose purpose) {
        repository.replaceOtp(user, "new-hash", purpose, NOW, user.getOtpSendWindowStartedAt(), 3);
        var operation = captureModify();
        Document query = operation.query();
        assertEligible(query, purpose);
        assertThat(query).containsEntry("otp", user.getOtp()).containsEntry("otpExpiredAt", user.getOtpExpiredAt())
                .containsEntry("otpPurpose", user.getOtpPurpose()).containsEntry("otpLastSentAt", user.getOtpLastSentAt())
                .containsEntry("otpSendWindowStartedAt", user.getOtpSendWindowStartedAt());
        assertThat(query.getList("$and", Document.class)).contains(new Document("otpSendCount", 2));
        Document set = operation.update().get("$set", Document.class);
        assertThat(set).containsEntry("otp", "new-hash").containsEntry("otpPurpose", purpose)
                .containsEntry("otpSendCount", 3).containsEntry("otpVerificationAttempts", 0)
                .containsEntry("otpExpiredAt", NOW.plusMinutes(5));
        assertThat(set).doesNotContainKeys("password", "status", "role", "fullName");
    }

    @Test
    void legacySendCounterCanMatchMissingOrZero() {
        user.setOtpSendCount(0);
        repository.replaceOtp(user, "new-hash", OtpPurpose.REGISTER, NOW, NOW, 1);
        Document counter = captureModify().query().getList("$and", Document.class).getFirst();
        assertThat(counter.getList("$or", Document.class)).containsExactly(
                new Document("otpSendCount", 0), new Document("otpSendCount", new Document("$exists", false)));
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void attemptReservationHasLiveCodeAndAtomicBoundedIncrement(OtpPurpose purpose) {
        repository.reserveOtpAttempt(user, purpose, NOW, 5);
        var operation = captureModify();
        assertEligible(operation.query(), purpose);
        assertCurrentCode(operation.query(), purpose);
        List<Document> alternatives = operation.query().getList("$and", Document.class).getFirst()
                .getList("$or", Document.class);
        assertThat(alternatives).containsExactly(
                new Document("otpVerificationAttempts", new Document("$lt", 5)),
                new Document("otpVerificationAttempts", new Document("$exists", false)));
        assertThat(operation.update()).containsOnlyKeys("$inc");
        assertThat(operation.update().get("$inc", Document.class)).containsEntry("otpVerificationAttempts", 1);
    }

    @ParameterizedTest
    @EnumSource(OtpPurpose.class)
    void consumeConditionallyClearsCodeInSameUpdateAsAccountChange(OtpPurpose purpose) {
        repository.consumeOtp(user, purpose, "new-password-hash", NOW);
        var operation = captureModify();
        assertCurrentCode(operation.query(), purpose);
        assertEligible(operation.query(), purpose);
        assertClearsCodeButPreservesSendLimits(operation.update());
        Document set = operation.update().get("$set", Document.class);
        if (purpose == OtpPurpose.REGISTER) {
            assertThat(set).containsEntry("status", UserStatus.ACTIVE).doesNotContainKey("password");
        } else {
            assertThat(set).containsEntry("password", "new-password-hash").doesNotContainKey("status");
        }
        assertThat(operation.query()).doesNotContainKey("otpVerificationAttempts");
    }

    @Test
    void delayedDeliveryFailureOnlyClearsTheSameIssuedCode() {
        repository.invalidateOtp(user);
        var query = ArgumentCaptor.forClass(Query.class);
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).updateFirst(query.capture(), update.capture(), eq(User.class));
        assertThat(query.getValue().getQueryObject()).containsEntry("_id", user.getId())
                .containsEntry("otp", user.getOtp()).containsEntry("otpPurpose", user.getOtpPurpose())
                .containsEntry("otpLastSentAt", user.getOtpLastSentAt());
        assertClearsCodeButPreservesSendLimits(update.getValue().getUpdateObject());
    }

    @Test
    void loginUpdatesOnlyMetadataAndDoesNotResurrectOtpOrPassword() {
        repository.updateLoginMetadata(user, NOW);
        var operation = captureModify();
        assertEligible(operation.query(), OtpPurpose.RESET_PASSWORD);
        assertThat(operation.update().get("$set", Document.class)).containsOnlyKeys("lastLogin", "failedLoginAttempts");
    }

    @Test
    void profileWithoutNewAvatarDoesNotOverwriteAvatarOrAuthState() {
        repository.updateProfileFields(user, false, null);
        assertThat(captureModify().update().get("$set", Document.class))
                .containsOnlyKeys("fullName", "phone", "address", "updatedAt");
    }

    @Test
    void profileWithNewAvatarOnlyAddsAvatarToProfileUpdate() {
        user.setAvatar("https://example.com/avatar.png");
        repository.updateProfileFields(user, true, null);
        assertThat(captureModify().update().get("$set", Document.class))
                .containsOnlyKeys("fullName", "phone", "address", "updatedAt", "avatar", "avatarPublicId")
                .containsEntry("avatar", user.getAvatar());
    }

    @Test
    void changingPasswordChecksOldHashAndInvalidatesOutstandingOtp() {
        assertThat(repository.changePasswordIfUnchanged(user, "new-hash", NOW)).isFalse();
        var operation = captureModify();
        assertEligible(operation.query(), OtpPurpose.RESET_PASSWORD);
        assertClearsCodeButPreservesSendLimits(operation.update());
        assertThat(operation.update().get("$set", Document.class)).containsEntry("password", "new-hash");
        assertThat(operation.update().get("$inc", Document.class)).containsEntry("tokenVersion", 1);
    }

    @Test
    void accessChangeChecksPreviousStateAndRevokesTokensInTheSameUpdate() {
        repository.updateAccessIfUnchanged(user, backend.model.UserEnum.ADMIN, true, NOW);
        var operation = captureModify();
        assertThat(operation.query()).containsEntry("tokenVersion", user.getTokenVersion());
        assertThat(operation.update().get("$set", Document.class)).containsEntry("locked", true).containsEntry("role", backend.model.UserEnum.ADMIN);
        assertThat(operation.update().get("$inc", Document.class)).containsEntry("tokenVersion", 1);
        assertThat(operation.update().get("$unset", Document.class)).containsOnlyKeys("otp", "otpExpiredAt", "otpPurpose", "lockedUntil");
        assertThat(operation.update().get("$set", Document.class)).containsEntry("otpVerificationAttempts", 0)
                .doesNotContainKeys("otpSendCount", "otpLastSentAt", "otpSendWindowStartedAt");
    }

    private Operation captureModify() {
        var query = ArgumentCaptor.forClass(Query.class);
        var update = ArgumentCaptor.forClass(Update.class);
        var options = ArgumentCaptor.forClass(FindAndModifyOptions.class);
        verify(mongoTemplate).findAndModify(query.capture(), update.capture(), options.capture(), eq(User.class));
        assertThat(options.getValue().isReturnNew()).isTrue();
        assertThat(options.getValue().isUpsert()).isFalse();
        return new Operation(query.getValue().getQueryObject(), update.getValue().getUpdateObject());
    }

    private void assertEligible(Document query, OtpPurpose purpose) {
        assertThat(query).containsEntry("_id", user.getId()).containsEntry("locked", new Document("$ne", true))
                .containsEntry("status", purpose == OtpPurpose.REGISTER ? UserStatus.PENDING_VERIFICATION : UserStatus.ACTIVE);
        if (purpose == OtpPurpose.RESET_PASSWORD) assertThat(query).containsEntry("password", user.getPassword());
    }

    private void assertCurrentCode(Document query, OtpPurpose purpose) {
        assertThat(query).containsEntry("otp", user.getOtp()).containsEntry("otpPurpose", purpose)
                .containsEntry("otpExpiredAt", new Document("$gt", NOW));
    }

    private void assertClearsCodeButPreservesSendLimits(Document update) {
        assertThat(update.get("$unset", Document.class)).containsOnlyKeys("otp", "otpExpiredAt", "otpPurpose");
        assertThat(update.get("$set", Document.class)).containsEntry("otpVerificationAttempts", 0)
                .doesNotContainKeys("otpLastSentAt", "otpSendWindowStartedAt", "otpSendCount");
    }

    private record Operation(Document query, Document update) {}
}
