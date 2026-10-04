package backend.dto.user;

import backend.model.UserEnum;
import backend.model.UserStatus;

public record AccountAccessDTO(String id, UserEnum role, UserStatus status, boolean locked) {}
