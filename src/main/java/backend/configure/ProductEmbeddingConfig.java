package backend.configure;

import com.google.genai.Client;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.google.genai.embedding.GoogleGenAiEmbeddingConnectionDetails;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingModel;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingOptions;
import org.springframework.context.annotation.*;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;

/** No network call at startup; uses the same API key, timeout and SDK client as chat. */
@Configuration(proxyBeanMethods = false)
@Conditional(ProductChatConfig.HasGeminiKey.class)
public class ProductEmbeddingConfig {
    @Bean
    EmbeddingModel productEmbeddingModel(Client productChatGeminiClient) {
        var connection = GoogleGenAiEmbeddingConnectionDetails.builder().genAiClient(productChatGeminiClient).build();
        var options = GoogleGenAiTextEmbeddingOptions.builder().model("gemini-embedding-001").dimensions(3072).build();
        return new GoogleGenAiTextEmbeddingModel(connection, options,
                new RetryTemplate(RetryPolicy.builder().maxRetries(0).build()));
    }
}
