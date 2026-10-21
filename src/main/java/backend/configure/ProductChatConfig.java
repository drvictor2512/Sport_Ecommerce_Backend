package backend.configure;

import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import com.google.genai.types.HttpRetryOptions;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.util.StringUtils;

@Configuration(proxyBeanMethods = false)
@Conditional(ProductChatConfig.HasGeminiKey.class)
public class ProductChatConfig {
    @Bean(destroyMethod = "close")
    Client productChatGeminiClient(@Value("${app.gemini.api-key:}") String key,
                                  @Value("${app.gemini.timeout-ms:20000}") int timeout) {
        return Client.builder().apiKey(key.trim()).vertexAI(false)
                .httpOptions(HttpOptions.builder().timeout(timeout)
                        .retryOptions(HttpRetryOptions.builder().attempts(1).build()).build()).build();
    }

    @Bean
    ChatClient productChatClient(Client productChatGeminiClient,
                                @Value("${app.gemini.model:gemini-2.5-flash}") String model) {
        var options = GoogleGenAiChatOptions.builder().model(model).temperature(0.2)
                .maxOutputTokens(2048).responseMimeType("application/json").build();
        var chatModel = GoogleGenAiChatModel.builder().genAiClient(productChatGeminiClient).options(options)
                .retryTemplate(new RetryTemplate(RetryPolicy.builder().maxRetries(0).build())).build();
        return ChatClient.create(chatModel);
    }

    static class HasGeminiKey implements Condition {
        @Override
        public boolean matches(ConditionContext context, org.springframework.core.type.AnnotatedTypeMetadata metadata) {
            return StringUtils.hasText(context.getEnvironment().getProperty("app.gemini.api-key"));
        }
    }
}
