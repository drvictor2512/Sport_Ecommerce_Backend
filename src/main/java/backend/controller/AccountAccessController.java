package backend.controller;

import backend.dto.user.*;
import backend.service.AccountAccessService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/users")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Thành công")
@Tag(name = "Admin Accounts", description = "Quản trị quyền và trạng thái khóa; ADMIN")
@SecurityRequirement(name = "bearerAuth")
public class AccountAccessController {
    private final AccountAccessService access;
    public AccountAccessController(AccountAccessService access) { this.access = access; }
    @PutMapping("/{id}/access")
    @Operation(summary = "Đổi quyền/khóa tài khoản", description = "role và locked bắt buộc. Thu hồi toàn bộ token cũ và xóa OTP hiện tại, giữ các giới hạn gửi OTP. CAS thay đổi quyền/khóa và audit cùng transaction; actor lấy từ JWT. Cần MongoDB replica set/sharded cluster. Không phải API bootstrap ADMIN công khai; không bổ sung chính sách last-admin/self-demotion ở E2.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy tài khoản")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Tài khoản đã thay đổi đồng thời")
    public ApiResponse<AccountAccessDTO> update(@PathVariable String id, @Valid @RequestBody UpdateAccountAccessRequest request, Authentication authentication) {
        return ApiResponse.success(access.update(authentication.getName(), id, request), "Đã cập nhật quyền/khóa và thu hồi toàn bộ token cũ");
    }
}
