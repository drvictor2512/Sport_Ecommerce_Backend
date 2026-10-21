package backend.controller;

import backend.dto.user.*;
import backend.service.AccountAccessService;
import backend.service.AdminAccountQueryService;
import backend.dto.common.PageResponse;
import org.springdoc.core.annotations.ParameterObject;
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
    private final AdminAccountQueryService accounts;
    public AccountAccessController(AccountAccessService access, AdminAccountQueryService accounts) {
        this.access = access;
        this.accounts = accounts;
    }

    @GetMapping
    @Operation(summary = "ADMIN: danh sách tài khoản", description = "Phân trang từ 0, size 1–100; mặc định createdAt DESC/id ASC. "
            + "keyword tìm tên hoặc email; kết hợp AND với role, status và locked. Không trả mật khẩu, OTP, token hoặc dữ liệu phiên. "
            + "locked là cờ khóa quản trị, khác status và khóa tạm do đăng nhập sai. Dùng id và role hiện tại với PUT /api/admin/users/{id}/access. "
            + "Count và nội dung đọc riêng, không phải snapshot.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Filter hoặc thông số phân trang không hợp lệ")
    public ApiResponse<PageResponse<AdminAccountDTO>> list(@ParameterObject @Valid @ModelAttribute AdminAccountSearchRequest request) {
        return ApiResponse.success(accounts.list(request), "Lấy danh sách tài khoản thành công");
    }

    @PutMapping("/{id}/access")
    @Operation(summary = "Đổi quyền/khóa tài khoản", description = "role và locked bắt buộc. Thu hồi toàn bộ token cũ và xóa OTP hiện tại, giữ các giới hạn gửi OTP. CAS thay đổi quyền/khóa trong transaction; actor lấy từ JWT. Cần MongoDB replica set/sharded cluster. Không phải API bootstrap ADMIN công khai; không bổ sung chính sách last-admin/self-demotion ở E2.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Không tìm thấy tài khoản")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Tài khoản đã thay đổi đồng thời")
    public ApiResponse<AccountAccessDTO> update(@PathVariable String id, @Valid @RequestBody UpdateAccountAccessRequest request, Authentication authentication) {
        return ApiResponse.success(access.update(authentication.getName(), id, request), "Đã cập nhật quyền/khóa và thu hồi toàn bộ token cũ");
    }
}
