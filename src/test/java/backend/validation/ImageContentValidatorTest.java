package backend.validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import static org.assertj.core.api.Assertions.*;

class ImageContentValidatorTest {
    private final ImageContentValidator validator = new ImageContentValidator();

    @ParameterizedTest @ValueSource(strings = {"png", "jpeg"})
    void realImagesAreDecodedAndReencodedRegardlessOfUntrustedFilename(String format) throws Exception {
        byte[] bytes = imageBytes(2, 2, format);
        var file = new MockMultipartFile("image", "../../untrusted.exe", "application/octet-stream", bytes);
        var result = validator.validate(file);
        assertThat(result.format()).isEqualTo(format.equals("jpeg") ? "jpg" : format);
        assertThat(ImageIO.read(new java.io.ByteArrayInputStream(result.bytes()))).isNotNull();
    }
    @ParameterizedTest @ValueSource(strings = {"<svg onload='alert(1)'/>", "<html>not an image</html>", "GIF89a", ""})
    void fakeImagesAreRejectedEvenWithPngNameAndMime(String payload) {
        assertThatThrownBy(() -> validator.validate(new MockMultipartFile("image", "safe.png", "image/png", payload.getBytes())))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void nullImageIsRejected() { assertThatThrownBy(() -> validator.validate(null)).isInstanceOf(IllegalArgumentException.class); }
    @Test void excessiveDimensionsAreRejectedBeforeFullDecode() throws Exception {
        assertThatThrownBy(() -> validator.validate(new MockMultipartFile("image", imageBytes(4097, 1, "png"))))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void oversizedEncodedFileIsRejected() {
        assertThatThrownBy(() -> validator.validate(new MockMultipartFile("image", new byte[2 * 1024 * 1024 + 1])))
                .isInstanceOf(IllegalArgumentException.class);
    }
    private byte[] imageBytes(int width, int height, String format) throws Exception {
        var output = new ByteArrayOutputStream(); ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, output);
        return output.toByteArray();
    }
}
