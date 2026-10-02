package backend.model;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "users")
public class User {

    @Id
    private String id;

    private String email;
    private String password;
    private String fullName;
    private String phone;
    private String address;
    private String avatar;

    private UserEnum role;
    private UserStatus status;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime lastLogin;

    // OTP
    private String otp;
    private LocalDateTime otpExpiredAt;
    private OtpPurpose otpPurpose;
    private LocalDateTime otpLastSentAt;
    private LocalDateTime otpSendWindowStartedAt;
    private int otpSendCount;
    private int otpVerificationAttempts;

    // Lock account
    private int failedLoginAttempts;
    private boolean locked;
    private LocalDateTime lockedUntil;
}

