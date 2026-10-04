package backend.service;

import backend.dto.user.*;
import backend.exception.*;
import backend.mapper.UserMapper;
import backend.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Service
@Slf4j
public class AccountAccessService {
    private final UserRepository users;
    public AccountAccessService(UserRepository users) { this.users = users; }

    public AccountAccessDTO update(String actorId, String userId, UpdateAccountAccessRequest request) {
        var expected = users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));
        if (request.getRole() == null || request.getLocked() == null) throw new IllegalArgumentException("Thiếu quyền hoặc trạng thái khóa");
        var changed = users.updateAccessIfUnchanged(expected, request.getRole(), request.getLocked(), LocalDateTime.now(ZoneOffset.UTC));
        if (changed == null) throw new ResourceConflictException("Tài khoản đã thay đổi. Vui lòng tải lại");
        log.info("Account access changed by actor {} for account {}; previous tokens revoked", actorId, userId);
        return new AccountAccessDTO(changed.getId(), changed.getRole(), changed.getStatus(), changed.isLocked());
    }
}
