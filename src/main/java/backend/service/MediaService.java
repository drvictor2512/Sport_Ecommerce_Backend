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

    public MediaService(ImageContentValidator validator, CloudinaryService cloudinary) {
        this(validator, cloudinary, null);
    }
    @org.springframework.beans.factory.annotation.Autowired
    public MediaService(ImageContentValidator validator, CloudinaryService cloudinary, MediaCleanupService cleanup) {
        this.validator = validator; this.cloudinary = cloudinary; this.cleanup = cleanup;
    }

    public void queue(Collection<String> publicIds, String reason) {
        if (cleanup != null) cleanup.queue(publicIds, reason);
    }

    public List<UploadedImage> uploadImages(List<MultipartFile> files) {
        if (files == null || files.isEmpty() || files.size() > 6) throw new IllegalArgumentException("Cần 1 đến 6 ảnh");
        // Validate all files before the first remote upload.
        var validated = files.stream().map(validator::validate).toList();
        List<UploadedImage> result = new ArrayList<>();
        List<String> attemptedIds = new ArrayList<>();
        try {
            for (var image : validated) {
                String id = CloudinaryService.MANAGED_PREFIX + UUID.randomUUID();
                attemptedIds.add(id);
                result.add(cloudinary.upload(image, id));
            }
        } catch (RuntimeException failure) {
            if (cleanup != null && !attemptedIds.isEmpty()) cleanup.queue(attemptedIds, "UPLOAD_ROLLBACK");
            throw failure;
        }
        return List.copyOf(result);
    }
}
