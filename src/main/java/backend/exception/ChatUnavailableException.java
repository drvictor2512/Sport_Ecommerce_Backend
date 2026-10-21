package backend.exception;

public class ChatUnavailableException extends RuntimeException {
    private final int status;

    public ChatUnavailableException(int status) {
        super(status == 503 ? "Chatbot chưa được cấu hình hoặc đang bận. Vui lòng thử lại sau"
                : "Chưa nhận được câu trả lời hợp lệ từ AI. Vui lòng thử lại sau");
        this.status = status;
    }

    public int getStatus() { return status; }
}
