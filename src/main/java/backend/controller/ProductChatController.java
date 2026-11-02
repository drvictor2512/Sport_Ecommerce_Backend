package backend.controller;

import backend.dto.chat.ProductChatRequest;
import backend.dto.chat.ProductChatResponse;
import backend.dto.chat.ChatHistoryRequest;
import backend.dto.chat.ChatHistoryDTO;
import backend.dto.common.PageResponse;
import backend.dto.user.ApiResponse;
import backend.service.ProductChatConversationService;
import backend.service.ChatHistoryService;
import org.springdoc.core.annotations.ParameterObject;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/chatbot")
@Tag(name = "AI Chatbot", description = "Tư vấn sản phẩm bằng Gemini dựa trên catalog hiện tại; hỗ trợ guest và người dùng đã đăng nhập")
public class ProductChatController {
    private final ProductChatConversationService chat;
    private final ChatHistoryService history;

    public ProductChatController(ProductChatConversationService chat, ChatHistoryService history) {
        this.chat = chat;
        this.history = history;
    }

    @PostMapping("/messages")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Hỏi và nhận gợi ý sản phẩm", description = "Câu hỏi tối đa 1000 ký tự; history tùy chọn, tối đa 8 lượt USER/ASSISTANT, mỗi lượt 4000 ký tự. "
            + "Guest không gửi Authorization: frontend tự lưu local và gửi các lượt gần nhất qua history. "
            + "User/Admin gửi JWT: backend lấy 8 tin gần nhất của tài khoản từ MongoDB, bỏ qua history do client gửi, rồi lưu câu hỏi và câu trả lời khi thành công. "
            + "Tìm theo loại, thương hiệu, giá VND và tên/mô tả; trả tối đa 5 sản phẩm ACTIVE, còn hàng, chưa xóa. "
            + "Chỉ đọc catalog, không thêm giỏ hoặc đặt hàng. Giá/tồn kho kiểm tra lại lúc checkout. Nội dung được gửi tới Gemini.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Lời trả lời và danh sách gợi ý, có thể rỗng")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Câu hỏi/history không hợp lệ")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Có gửi Authorization nhưng token không hợp lệ hoặc hết hạn")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "502", description = "Gemini lỗi, timeout hoặc trả dữ liệu không hợp lệ")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503", description = "Chưa cấu hình AI, đang bận hoặc DB không khả dụng")
    public ResponseEntity<ApiResponse<ProductChatResponse>> chat(@Valid @RequestBody ProductChatRequest request,
            Authentication authentication, @RequestHeader(value = "Authorization", required = false) String authorization) {
        String userId = authenticatedUser(authentication);
        if (authorization != null && userId == null)
            throw new BadCredentialsException("Token không hợp lệ hoặc hết hạn. Vui lòng đăng nhập lại");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(chat.chat(request, userId), "Tư vấn sản phẩm thành công"));
    }

    @GetMapping("/history")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Lịch sử chat của mình", description = "User/Admin đã đăng nhập; không nhận userId từ client. "
            + "Phân trang từ 0, size 1–100, mặc định 20; mới nhất trước. Lưu câu hỏi và nội dung câu trả lời, không lưu thẻ gợi ý sản phẩm. "
            + "sender là USER hoặc ASSISTANT. Guest lưu lịch sử ở frontend, không đọc được API này.")
    public ResponseEntity<ApiResponse<PageResponse<ChatHistoryDTO>>> history(Authentication authentication,
            @ParameterObject @Valid @ModelAttribute ChatHistoryRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(
                history.list(authenticatedUser(authentication), request), "Lấy lịch sử chat thành công"));
    }

    private String authenticatedUser(Authentication authentication) {
        return authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken ? null : authentication.getName();
    }
}
