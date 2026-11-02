package backend.service;

import backend.exception.ResourceConflictException;
import backend.model.*;
import backend.repository.MediaCleanupRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MediaCleanupServiceTest {
    private final MediaCleanupRepository tasks = mock(MediaCleanupRepository.class);
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final CloudinaryService cloud = mock(CloudinaryService.class);
    private final String id = CloudinaryService.MANAGED_PREFIX + UUID.randomUUID();

    @Test void cleanupIsDisabledByDefaultWithoutReadingOrDeletingAnything() {
        assertThatThrownBy(() -> new MediaCleanupService(tasks, mongo, cloud, false).execute("task-id"))
                .isInstanceOf(ResourceConflictException.class);
        verifyNoInteractions(tasks, mongo, cloud);
    }
    @Test void liveProductReferencePreventsDeletion() {
        when(tasks.findById("task-id")).thenReturn(Optional.of(MediaCleanupTask.builder().id("task-id").publicId(id).build()));
        when(mongo.exists(any(Query.class), eq(Product.class))).thenReturn(true);
        assertThatThrownBy(() -> new MediaCleanupService(tasks, mongo, cloud, true).execute("task-id"))
                .isInstanceOf(ResourceConflictException.class);
        verifyNoInteractions(cloud); verify(tasks, never()).save(any());
    }
    @Test void unreferencedManagedImageCanBeDeletedAndMarkedCompleted() {
        var task = MediaCleanupTask.builder().id("task-id").publicId(id).build();
        when(tasks.findById("task-id")).thenReturn(Optional.of(task));
        new MediaCleanupService(tasks, mongo, cloud, true).execute("task-id");
        verify(cloud).destroyManagedImage(id); assertThat(task.isCompleted()).isTrue(); verify(tasks).save(task);
    }
    @Test void oldUrlsAndUnmanagedIdsAreNeverQueued() {
        new MediaCleanupService(tasks, mongo, cloud, false).queue(List.of("https://example.com/image.png", "legacy-id"), "TEST");
        verifyNoInteractions(tasks, cloud, mongo);
    }
}
