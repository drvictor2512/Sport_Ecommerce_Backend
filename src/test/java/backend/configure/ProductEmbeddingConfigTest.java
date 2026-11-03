package backend.configure;

import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingModel;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class ProductEmbeddingConfigTest {
    final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ProductChatConfig.class, ProductEmbeddingConfig.class);

    @Test
    void noKeyNeedsNoEmbeddingBeanAndMakesNoProviderCall() {
        runner.withPropertyValues("app.gemini.api-key=").run(app ->
                assertThat(app).hasNotFailed().doesNotHaveBean(EmbeddingModel.class));
    }

    @Test
    void existingKeyBuilds3072DimensionGeminiEmbeddingWithoutCallingProvider() {
        runner.withPropertyValues("app.gemini.api-key=test-key", "app.gemini.model=gemini-test").run(app -> {
            assertThat(app).hasNotFailed().hasSingleBean(EmbeddingModel.class);
            var model = (GoogleGenAiTextEmbeddingModel) app.getBean(EmbeddingModel.class);
            assertThat(model.options.getModel()).isEqualTo("gemini-embedding-001");
            assertThat(model.options.getDimensions()).isEqualTo(3072);
        });
    }
}
