package backend.exception;

public class OtpDeliveryException extends RuntimeException {
    private final long retryAfterSeconds;

    public OtpDeliveryException(long retryAfterSeconds, Throwable cause) {
        super("Không gửi được email OTP. Vui lòng chờ rồi yêu cầu mã mới", cause);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
