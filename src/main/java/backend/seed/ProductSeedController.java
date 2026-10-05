package backend.seed;

import org.springframework.security.core.Authentication;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import backend.dto.user.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/seed")
@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Thành công")
@Tag(name = "Admin Seed", description = "Tạo dữ liệu mẫu cho phát triển/demo; ADMIN. Mỗi Product và audit PRODUCT_CREATED cùng transaction; batch không atomic.")
@SecurityRequirement(name = "bearerAuth")
public class ProductSeedController {

    @Autowired
    private ProductSeedService productSeedService;

    @PostMapping("/products")
    @Operation(summary = "Tạo sản phẩm mẫu", description = "Thao tác ghi database, không phải xem trước và không chống tạo trùng khi gọi lại. Nếu chưa có danh mục con thì tạo 0 sản phẩm. Chỉ dùng có chủ ý trên môi trường demo/phát triển; không chạy để kiểm tra Swagger trên Atlas dùng chung.")
    public ApiResponse<Integer> seedProducts(Authentication authentication) {
        int count = productSeedService.seedProducts(authentication.getName());

        return ApiResponse.success(count, "Đã tạo sản phẩm mẫu");
    }
}
