package backend.seed;

import backend.seed.ProductSeedService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import backend.dto.user.ApiResponse;

@RestController
@RequestMapping("/api/seed")
public class ProductSeedController {

    @Autowired
    private ProductSeedService productSeedService;

    @PostMapping("/products")
    public ApiResponse<Integer> seedProducts() {
        int count = productSeedService.seedProducts();

        return ApiResponse.success(count, "Đã tạo sản phẩm mẫu");
    }
}
