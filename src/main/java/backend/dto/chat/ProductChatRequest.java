package backend.dto.chat;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

public record ProductChatRequest(
        @NotBlank @Size(max = 1000) String message,
        @Size(max = 8) List<@NotNull @Valid Turn> history) {
    public record Turn(@NotNull Role role, @NotBlank @Size(max = 4000) String content) {}
    public enum Role { USER, ASSISTANT }
}
