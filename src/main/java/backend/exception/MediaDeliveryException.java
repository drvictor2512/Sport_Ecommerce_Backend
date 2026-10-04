package backend.exception;

public class MediaDeliveryException extends RuntimeException {
    public MediaDeliveryException() { super("Dịch vụ ảnh tạm thời không khả dụng. Vui lòng thử lại"); }
}
