package backend.service;

import backend.exception.MediaDeliveryException;
import backend.validation.ImageContentValidator;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.*;
import javax.imageio.ImageIO;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MediaServiceTest {
    private final CloudinaryService cloud = mock(CloudinaryService.class);
    private final MediaCleanupService cleanup = mock(MediaCleanupService.class);
    private final MediaService service = new MediaService(new ImageContentValidator(), cloud, cleanup);

    @Test void invalidSecondImagePreventsEveryRemoteUpload() throws Exception {
        assertThatThrownBy(() -> service.uploadImages(List.of(image(), new MockMultipartFile("images", "fake.png", "image/png", "not an image".getBytes()))))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(cloud, cleanup);
    }

    @Test void failedSecondUploadQueuesBothAttemptedIdsWithoutDeletingAnything() throws Exception {
        when(cloud.upload(any(), anyString())).thenAnswer(invocation -> new CloudinaryService.UploadedImage("https://example.com/image.png", invocation.getArgument(1)))
                .thenThrow(new MediaDeliveryException());
        assertThatThrownBy(() -> service.uploadImages(List.of(image(), image()))).isInstanceOf(MediaDeliveryException.class);
        var ids = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(cleanup).queue(ids.capture(), eq("UPLOAD_ROLLBACK"));
        assertThat(ids.getValue()).hasSize(2).allMatch(id -> CloudinaryService.isManagedId((String) id));
        verify(cloud, never()).destroyManagedImage(anyString());
    }

    @Test void successfulUploadUsesUniqueServerOwnedPublicIds() throws Exception {
        when(cloud.upload(any(), anyString())).thenAnswer(invocation -> new CloudinaryService.UploadedImage("https://example.com/image.png", invocation.getArgument(1)));
        var result = service.uploadImages(List.of(image(), image()));
        assertThat(result).hasSize(2);
        assertThat(result.get(0).publicId()).isNotEqualTo(result.get(1).publicId());
        verifyNoInteractions(cleanup);
    }

    static MockMultipartFile image() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", output);
        return new MockMultipartFile("images", "image.png", "image/png", output.toByteArray());
    }
}
