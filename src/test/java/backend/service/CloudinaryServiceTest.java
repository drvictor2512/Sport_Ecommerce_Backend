package backend.service;

import backend.exception.MediaDeliveryException;
import backend.validation.ImageContentValidator.ValidatedImage;
import com.cloudinary.*;
import org.junit.jupiter.api.*;
import java.io.IOException;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CloudinaryServiceTest {
    private final Cloudinary cloud = mock(Cloudinary.class);
    private final Uploader uploader = mock(Uploader.class);
    private final String id = CloudinaryService.MANAGED_PREFIX + UUID.randomUUID();
    private final CloudinaryService service = new CloudinaryService(cloud, 3000, 10000);
    @BeforeEach void setup() { when(cloud.uploader()).thenReturn(uploader); }

    @Test void uploadSetsOwnershipAndTheActualSdkTimeoutOptionNames() throws Exception {
        when(uploader.upload(any(), anyMap())).thenReturn(Map.of("public_id", id, "secure_url", "https://example.com/image.png"));
        var result = service.upload(new ValidatedImage(new byte[]{1}, "png"), id);
        var options = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(uploader).upload(any(), options.capture());
        assertThat(options.getValue()).containsEntry("connect_timeout", 3000).containsEntry("timeout", 10000)
                .containsEntry("connection_request_timeout", 3000).containsEntry("overwrite", false).containsEntry("public_id", id);
        assertThat(result.publicId()).isEqualTo(id);
    }
    @Test void providerFailureIs502NotAClientValidationError() throws Exception {
        when(uploader.upload(any(), anyMap())).thenThrow(new IOException("private-upstream-details"));
        assertThatThrownBy(() -> service.upload(new ValidatedImage(new byte[]{1}, "png"), id))
                .isInstanceOf(MediaDeliveryException.class).hasMessageNotContaining("private-upstream-details");
    }
    @Test void malformedUploadResultIsRejected() throws Exception {
        when(uploader.upload(any(), anyMap())).thenReturn(Map.of("secure_url", "http://example.com/not-secure"));
        assertThatThrownBy(() -> service.upload(new ValidatedImage(new byte[]{1}, "png"), id)).isInstanceOf(MediaDeliveryException.class);
    }
    @Test void unmanagedIdCanNeverBeDeleted() {
        assertThatThrownBy(() -> service.destroyManagedImage("old-legacy-image")).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(uploader);
    }
    @Test void alreadyDeletedImageMakesCleanupRetryIdempotent() throws Exception {
        when(uploader.destroy(eq(id), anyMap())).thenReturn(Map.of("result", "not found"));
        assertThatCode(() -> service.destroyManagedImage(id)).doesNotThrowAnyException();
    }
}
