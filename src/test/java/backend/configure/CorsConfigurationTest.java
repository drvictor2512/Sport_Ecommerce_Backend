package backend.configure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class CorsConfigurationTest {
    private final SecurityConfig configuration = new SecurityConfig();

    @Test
    void originListIsTrimmedDeduplicatedAndNeverAutomaticallyWildcarded() {
        var cors = configuration.corsConfigurationSource(
                " http://localhost:3000, http://localhost:5173, ,http://localhost:3000 ")
                .getCorsConfigurations().get("/**");

        assertThat(cors.getAllowedOrigins()).containsExactly("http://localhost:3000", "http://localhost:5173");
        assertThat(cors.getAllowedHeaders()).contains("Authorization", "Content-Type");
        assertThat(cors.getAllowCredentials()).isFalse();
        assertThat(cors.getAllowedOriginPatterns()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ,  , "})
    void emptyConfigurationDoesNotAllowEveryOrigin(String origins) {
        var cors = configuration.corsConfigurationSource(origins).getCorsConfigurations().get("/**");

        assertThat(cors.getAllowedOrigins()).isEmpty();
        assertThat(cors.checkOrigin("http://untrusted.example")).isNull();
    }
}
