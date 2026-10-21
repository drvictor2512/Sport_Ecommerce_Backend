package backend.controller;

import backend.dto.chat.ProductChatRequest;
import backend.dto.chat.ProductChatResponse;
import backend.dto.user.ApiResponse;
import backend.service.ProductChatService;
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
    private final ProductChatService chat;

    public ProductChatController(ProductChatService chat) { this.chat = chat; }

    @PostMapping("/messages")
    @Operation(summary = "Hỏi và nhận gợi ý sản phẩm", description = "Câu hỏi tối đa 1000 ký tự; history tùy chọn, tối đa 8 lượt USER/ASSISTANT, mỗi lượt 4000 ký tự. "
            + "Không yêu cầu JWT. Frontend tự lưu lịch sử local và gửi các lượt gần nhất qua history; backend hiện không lưu hội thoại vào DB cho cả guest và user. "
            + "Tìm theo loại, thương hiệu, giá VND và tên/mô tả; trả tối đa 5 sản phẩm ACTIVE, còn hàng, chưa xóa. "
            + "Chỉ đọc catalog, không thêm giỏ hoặc đặt hàng. Giá/tồn kho kiểm tra lại lúc checkout. Nội dung được gửi tới Gemini.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Lời trả lời và danh sách gợi ý, có thể rỗng")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Câu hỏi/history không hợp lệ")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "502", description = "Gemini lỗi, timeout hoặc trả dữ liệu không hợp lệ")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503", description = "Chưa cấu hình AI, đang bận hoặc DB không khả dụng")
    public ResponseEntity<ApiResponse<ProductChatResponse>> chat(@Valid @RequestBody ProductChatRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(chat.chat(request), "Tư vấn sản phẩm thành công"));
    }
}
