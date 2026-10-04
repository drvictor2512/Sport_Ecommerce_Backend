package backend.validation;

import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import javax.imageio.*;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.*;
import java.util.Locale;

@Component
public class ImageContentValidator {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final long MAX_PIXELS = 8_000_000;
    public record ValidatedImage(byte[] bytes, String format) {}

    public ValidatedImage validate(MultipartFile file) {
        if (file == null || file.isEmpty()) throw invalid();
        if (file.getSize() > MAX_BYTES) throw new IllegalArgumentException("Ảnh vượt quá 2MB");
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length == 0 || bytes.length > MAX_BYTES) throw invalid();
            try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(input);
                if (!readers.hasNext()) throw invalid();
                ImageReader reader = readers.next();
                try {
                    String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                    if (!format.equals("png") && !format.equals("jpeg")) throw invalid();
                    reader.setInput(input, true, true);
                    int width = reader.getWidth(0), height = reader.getHeight(0);
                    if (width <= 0 || height <= 0 || width > 4096 || height > 4096 || (long) width * height > MAX_PIXELS) throw invalid();
                    var image = reader.read(0);
                    if (image == null) throw invalid();
                    var output = new ByteArrayOutputStream();
                    if (!ImageIO.write(image, format, output) || output.size() > MAX_BYTES) throw invalid();
                    return new ValidatedImage(output.toByteArray(), format.equals("jpeg") ? "jpg" : "png");
                } finally { reader.dispose(); }
            }
        } catch (IOException | IndexOutOfBoundsException e) { throw invalid(); }
    }

    private IllegalArgumentException invalid() {
        return new IllegalArgumentException("Chỉ chấp nhận ảnh PNG/JPEG hợp lệ, tối đa 4096px mỗi chiều và 8 triệu pixel");
    }
}
