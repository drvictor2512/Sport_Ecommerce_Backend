package backend.mapper;

import backend.dto.user.UserDTO;
import backend.model.User;

public final class UserMapper {
    private UserMapper() {}
    public static UserDTO toDTO(User user) {
        return UserDTO.builder().id(user.getId()).email(user.getEmail()).fullName(user.getFullName())
                .phone(user.getPhone()).address(user.getAddress()).avatar(user.getAvatar()).role(user.getRole())
                .status(user.getStatus()).createdAt(user.getCreatedAt()).updatedAt(user.getUpdatedAt()).lastLogin(user.getLastLogin()).build();
    }
}
