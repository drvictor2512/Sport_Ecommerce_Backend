package backend.service;

import com.cloudinary.Cloudinary;
import backend.exception.MediaDeliveryException;
import backend.validation.ImageContentValidator.ValidatedImage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Map;
import java.util.HashMap;
import java.net.URI;

@Service
public class CloudinaryService {
    public static final String MANAGED_PREFIX = "WWWJAVA/managed/";
    public record UploadedImage(String url, String publicId) {}
    private final Cloudinary cloudinary;
    private final int connectTimeout;
    private final int readTimeout;

    public CloudinaryService(Cloudinary cloudinary, @Value("${app.external.connect-timeout-ms:3000}") int connectTimeout,
                             @Value("${app.external.read-timeout-ms:10000}") int readTimeout) {
        if (connectTimeout <= 0 || readTimeout <= 0) throw new IllegalArgumentException("External service timeouts must be positive");
        this.cloudinary = cloudinary; this.connectTimeout = connectTimeout; this.readTimeout = readTimeout;
    }

    public UploadedImage upload(ValidatedImage image, String publicId) {
        if (!isManagedId(publicId)) throw new IllegalArgumentException("Invalid managed image identifier");
        Map<String, Object> options = options();
        options.put("public_id", publicId); options.put("overwrite", false); options.put("format", image.format());
        try {
            Map<?, ?> result = cloudinary.uploader().upload(image.bytes(), options);
            if (!publicId.equals(result.get("public_id")) || !(result.get("secure_url") instanceof String url)
                    || !"https".equals(URI.create(url).getScheme()) || URI.create(url).getHost() == null) throw new MediaDeliveryException();
            return new UploadedImage(url, publicId);
        } catch (IOException | RuntimeException e) { throw new MediaDeliveryException(); }
    }


    public static boolean isManagedId(String publicId) {
        return publicId != null && publicId.matches("WWWJAVA/managed/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    public void destroyManagedImage(String publicId) {
        if (!isManagedId(publicId)) throw new IllegalArgumentException("Only managed image identifiers can be deleted");
        try {
            Map<?, ?> result = cloudinary.uploader().destroy(publicId, options());
            Object outcome = result == null ? null : result.get("result");
            if (!"ok".equals(outcome) && !"not found".equals(outcome)) throw new MediaDeliveryException();
        } catch (IOException | RuntimeException e) {
            if (e instanceof IllegalArgumentException illegal) throw illegal;
            if (e instanceof MediaDeliveryException media) throw media;
            throw new MediaDeliveryException();
        }
    }

    private Map<String, Object> options() {
        Map<String, Object> result = new HashMap<>();
        result.put("resource_type", "image"); result.put("connect_timeout", connectTimeout);
        result.put("connection_request_timeout", connectTimeout); result.put("timeout", readTimeout);
        return result;
    }
}
