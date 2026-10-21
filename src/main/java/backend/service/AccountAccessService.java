package backend.service;

import backend.util.ActorValidation;
import backend.dto.user.*;
import backend.exception.*;
import backend.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class AccountAccessService {
    private final UserRepository users;
    private final AdminWrites writes;
    public AccountAccessService(UserRepository users, AdminWrites writes) { this.users = users; this.writes = writes; }

    public AccountAccessDTO update(String actorId, String userId, UpdateAccountAccessRequest request) {
        ActorValidation.requireActor(actorId);
        var expected = users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));
        if (request.getRole() == null || request.getLocked() == null) throw new IllegalArgumentException("Thiếu quyền hoặc trạng thái khóa");
        var changed = writes.updateAccess(expected, request.getRole(), request.getLocked(), actorId);
        if (changed == null) throw new ResourceConflictException("Tài khoản đã thay đổi. Vui lòng tải lại");
        log.info("Account access changed by actor {} for account {}; previous tokens revoked", actorId, userId);
        return new AccountAccessDTO(changed.getId(), changed.getRole(), changed.getStatus(), changed.isLocked());
    }
}
