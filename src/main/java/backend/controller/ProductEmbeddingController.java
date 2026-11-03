package backend.controller;

import backend.dto.user.ApiResponse;
import backend.service.ProductEmbeddingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.web.bind.annotation.*;

/** Existing /api/admin/** security rule requires ADMIN. Never runs on startup. */
@RestController
@RequestMapping("/api/admin/products/embeddings")
@SecurityRequirement(name = "bearerAuth")
public class ProductEmbeddingController {
    private final ProductEmbeddingService embeddings;
    public ProductEmbeddingController(ProductEmbeddingService embeddings) { this.embeddings = embeddings; }

    @PostMapping("/backfill")
    @Operation(summary = "Sinh embedding thủ công cho một batch nhỏ",
            description = "page bắt đầu từ 0; size 1-10 (mặc định 3). Bỏ qua vector hợp lệ; trả trạng thái từng sản phẩm. "
                    + "Khi hasMore=true gọi page tiếp theo với cùng size. Có thể chạy lại an toàn.")
    public ApiResponse<ProductEmbeddingService.Batch> backfill(@RequestParam(defaultValue = "0") int page,
                                                               @RequestParam(defaultValue = "3") int size) {
        return ApiResponse.success(embeddings.backfill(page, size), "Đã xử lý batch embedding");
    }
}
