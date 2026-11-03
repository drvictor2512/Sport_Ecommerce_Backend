package backend.configure;

import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

@Data
@Validated
@Component
@ConfigurationProperties("app.product-search")
public class ProductSearchProperties {
    private boolean enabled = true;
    @NotBlank @Size(max = 100) private String indexName = "product_vector_index";
    @Min(1000) @Max(60000) private long batchDelayMs = 1500;
}
