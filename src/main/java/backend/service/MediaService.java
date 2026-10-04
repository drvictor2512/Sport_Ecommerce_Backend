package backend.service;

import backend.service.CloudinaryService.UploadedImage;
import backend.validation.ImageContentValidator;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;

@Service
public class MediaService {
    private final ImageContentValidator validator;
    private final CloudinaryService cloudinary;
    private final MediaCleanupService cleanup;

    public MediaService(ImageContentValidator validator, CloudinaryService cloudinary, MediaCleanupService cleanup) {
        this.validator = validator; this.cloudinary = cloudinary; this.cleanup = cleanup;
    }

    public List<UploadedImage> uploadImages(List<MultipartFile> files) {
        if (files == null || files.isEmpty() || files.size() > 6) throw new IllegalArgumentException("Cần 1 đến 6 ảnh");
        // Validate all files before the first remote upload.
        var validated = files.stream().map(validator::validate).toList();
        List<UploadedImage> result = new ArrayList<>();
        List<String> attempted = new ArrayList<>();
        try {
            for (var image : validated) {
                String id = CloudinaryService.MANAGED_PREFIX + UUID.randomUUID();
                attempted.add(id); // A timed-out upload may have committed at the provider.
                result.add(cloudinary.upload(image, id));
            }
            return List.copyOf(result);
        } catch (RuntimeException e) {
            cleanup.queue(attempted, "UPLOAD_ROLLBACK");
            throw e;
        }
    }

    public void queue(List<String> publicIds, String reason) { cleanup.queue(publicIds, reason); }
}
