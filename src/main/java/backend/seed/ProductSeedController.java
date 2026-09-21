package backend.seed;

import backend.seed.ProductSeedService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/seed")
public class ProductSeedController {

    @Autowired
    private ProductSeedService productSeedService;

    @PostMapping("/products")
    public String seedProducts() {
        int count = productSeedService.seedProducts();

        return "Đã tạo " + count + " sản phẩm mẫu";
    }
}