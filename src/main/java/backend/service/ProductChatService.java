package backend.service;

import backend.dto.chat.ProductChatRequest;
import backend.dto.chat.ProductChatResponse;
import backend.dto.chat.ProductChatResponse.Suggestion;
import backend.exception.ChatUnavailableException;
import backend.model.Product;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.Semaphore;

@Service
public class ProductChatService {
    private final ProductChatAi ai;
    private final ProductChatCatalog catalog;
    private final Validator validator;
    private final Semaphore inFlight = new Semaphore(4);

    public ProductChatService(ProductChatAi ai, ProductChatCatalog catalog, Validator validator) {
        this.ai = ai;
        this.catalog = catalog;
        this.validator = validator;
    }

    public ProductChatResponse chat(ProductChatRequest request) {
        if (request == null) throw new IllegalArgumentException("Thiếu câu hỏi");
        var errors = validator.validate(request);
        if (!errors.isEmpty()) throw new ConstraintViolationException(errors);
        ai.requireReady();
        if (!inFlight.tryAcquire()) throw new ChatUnavailableException(503);
        try {
            var categories = catalog.categories();
            var intent = ai.interpretIntent(request, categories);
            requireValid(intent);
            if (intent.productSearch() && (intent.semanticQuery() == null || intent.semanticQuery().isBlank()))
                throw new ChatUnavailableException(502);
            if (intent.minPrice() != null && intent.maxPrice() != null
                    && intent.minPrice().compareTo(intent.maxPrice()) > 0)
                return new ProductChatResponse("Khoảng giá chưa hợp lệ. Bạn muốn tìm trong khoảng bao nhiêu đồng?", List.of());
            Set<String> knownCategories = new HashSet<>();
            categories.forEach(c -> knownCategories.add(c.subCategoryId()));
            if (intent.subCategoryIds() != null && !knownCategories.containsAll(intent.subCategoryIds()))
                throw new ChatUnavailableException(502);

            List<Product> candidates = intent.productSearch() ? catalog.search(intent) : List.of();
            if (intent.productSearch() && candidates.isEmpty())
                return new ProductChatResponse("Hiện chưa tìm thấy sản phẩm đang bán, còn hàng phù hợp với tiêu chí này. "
                        + "Bạn muốn đổi mức giá, thương hiệu hoặc loại sản phẩm không?", List.of());

            var answer = ai.answer(request, catalog.context(candidates, categories));
            requireValid(answer);
            Set<String> allowed = new HashSet<>();
            candidates.forEach(p -> allowed.add(p.getId()));
            Map<String, String> choices = new LinkedHashMap<>();
            for (var choice : answer.recommendations()) {
                if (!allowed.contains(choice.productId())) throw new ChatUnavailableException(502);
                choices.putIfAbsent(choice.productId(), choice.reason());
            }
            if (choices.isEmpty()) return new ProductChatResponse(answer.reply(), List.of());

            // Recheck visibility, price, and stock after the provider request; catalog data may have changed.
            Map<String, Product> current = new HashMap<>();
            catalog.findEligibleByIds(intent, choices.keySet()).forEach(p -> current.put(p.getId(), p));
            if (!current.keySet().containsAll(choices.keySet())
                    || candidates.stream().filter(p -> choices.containsKey(p.getId()))
                    .anyMatch(p -> changed(p, current.get(p.getId()))))
                return new ProductChatResponse("Thông tin sản phẩm vừa thay đổi. Bạn hãy gửi lại câu hỏi để nhận gợi ý mới nhất.", List.of());
            List<Suggestion> products = choices.entrySet().stream().map(entry -> {
                Product p = current.get(entry.getKey());
                return new Suggestion(p.getId(), p.getName(), p.getBrand(), p.getPrice(), p.getStockQuantity(),
                        p.getImageUrls() == null ? List.of() : List.copyOf(p.getImageUrls()), entry.getValue());
            }).toList();
            return new ProductChatResponse(answer.reply(), products);
        } finally {
            inFlight.release();
        }
    }

    private void requireValid(Object output) {
        if (output == null || !validator.validate(output).isEmpty()) throw new ChatUnavailableException(502);
    }

    private boolean changed(Product before, Product after) {
        return after == null || !Objects.equals(before.getPrice(), after.getPrice())
                || before.getStockQuantity() != after.getStockQuantity()
                || !Objects.equals(before.getName(), after.getName())
                || !Objects.equals(before.getBrand(), after.getBrand())
                || !Objects.equals(before.getDescription(), after.getDescription());
    }
}
