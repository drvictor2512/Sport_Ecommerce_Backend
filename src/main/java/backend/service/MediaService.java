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

    public MediaService(ImageContentValidator validator, CloudinaryService cloudinary) {
        this.validator = validator; this.cloudinary = cloudinary;
    }

    public List<UploadedImage> uploadImages(List<MultipartFile> files) {
        if (files == null || files.isEmpty() || files.size() > 6) throw new IllegalArgumentException("Cần 1 đến 6 ảnh");
        // Validate all files before the first remote upload.
        var validated = files.stream().map(validator::validate).toList();
        List<UploadedImage> result = new ArrayList<>();
        for (var image : validated) {
            String id = CloudinaryService.MANAGED_PREFIX + UUID.randomUUID();
            result.add(cloudinary.upload(image, id));
        }
        return List.copyOf(result);
    }
}
