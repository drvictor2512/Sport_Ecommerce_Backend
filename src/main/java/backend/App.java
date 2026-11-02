package backend;

import io.github.cdimascio.dotenv.Dotenv;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.nio.file.Files;
import java.nio.file.Path;

@SpringBootApplication
public class App {
    public static void main(String[] args) {
        Dotenv dotenv = loadDotenv();
        // Deployment environment / -D settings take precedence over local .env values.
        dotenv.entries().forEach(entry -> {
            if (System.getenv(entry.getKey()) == null && System.getProperty(entry.getKey()) == null) {
                System.setProperty(entry.getKey(), entry.getValue());
            }
        });
        validateMongoUri();
        SpringApplication.run(App.class, args);
    }

    private static Dotenv loadDotenv() {
        Path workingDirectory = Path.of("").toAbsolutePath().normalize();
        for (Path directory = workingDirectory; directory != null; directory = directory.getParent()) {
            Path localEnv = directory.resolve(".env");
            if (Files.isRegularFile(localEnv)) {
                return Dotenv.configure().directory(directory.toString()).ignoreIfMissing().load();
            }

            Path backendEnv = directory.resolve("Sport_Ecommerce_Backend").resolve(".env");
            if (Files.isRegularFile(backendEnv)) {
                return Dotenv.configure().directory(backendEnv.getParent().toString()).ignoreIfMissing().load();
            }
        }
        return Dotenv.configure().ignoreIfMissing().load();
    }

    private static void validateMongoUri() {
        String uri = System.getProperty("MONGODB_URI");
        if (uri == null) uri = System.getenv("MONGODB_URI");
        if (uri == null || !(uri.startsWith("mongodb://") || uri.startsWith("mongodb+srv://"))) {
            throw new IllegalArgumentException(
                    "MONGODB_URI must start with mongodb:// or mongodb+srv://; check the backend .env and IDE run configuration");
        }
    }
}
