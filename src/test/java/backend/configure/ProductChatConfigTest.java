package backend.configure;

import com.google.genai.Client;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class ProductChatConfigTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(ProductChatConfig.class);

    @Test
    void blankKeyDoesNotInitializeGeminiOrBlockStartup() {
        context.withPropertyValues("app.gemini.api-key=").run(app -> {
            assertThat(app).hasNotFailed().doesNotHaveBean(Client.class).doesNotHaveBean(ChatClient.class);
        });
    }

    @Test
    void configuredKeyBuildsSpringAiClientWithoutNetworkCall() {
        context.withPropertyValues("app.gemini.api-key=test-key").run(app -> {
            assertThat(app).hasNotFailed().hasSingleBean(Client.class).hasSingleBean(ChatClient.class);
        });
    }
}
