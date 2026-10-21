package backend.dto.user;

import backend.model.User;
import backend.model.UserEnum;
import backend.model.UserStatus;
import java.time.LocalDateTime;

public record AdminAccountDTO(String id, String fullName, String email, UserEnum role,
                              UserStatus status, boolean locked, LocalDateTime createdAt,
                              LocalDateTime lastLogin) {
    public static AdminAccountDTO from(User user) {
        return new AdminAccountDTO(user.getId(), user.getFullName(), user.getEmail(), user.getRole(),
                user.getStatus(), user.isLocked(), user.getCreatedAt(), user.getLastLogin());
    }
}
