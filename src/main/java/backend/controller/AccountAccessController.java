package backend.controller;

import backend.dto.user.*;
import backend.service.AccountAccessService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/users")
public class AccountAccessController {
    private final AccountAccessService access;
    public AccountAccessController(AccountAccessService access) { this.access = access; }
    @PutMapping("/{id}/access")
    public ApiResponse<AccountAccessDTO> update(@PathVariable String id, @Valid @RequestBody UpdateAccountAccessRequest request, Authentication authentication) {
        return ApiResponse.success(access.update(authentication.getName(), id, request), "Đã cập nhật quyền/khóa và thu hồi toàn bộ token cũ");
    }
}
