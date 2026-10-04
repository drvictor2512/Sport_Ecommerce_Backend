package backend.service;

import backend.exception.*;
import backend.model.*;
import backend.repository.MediaCleanupRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.List;

@Service
@Slf4j
public class MediaCleanupService {
    private final MediaCleanupRepository tasks;
    private final MongoTemplate mongo;
    private final CloudinaryService cloudinary;
    private final boolean enabled;

    public MediaCleanupService(MediaCleanupRepository tasks, MongoTemplate mongo, CloudinaryService cloudinary,
                               @Value("${app.media.cleanup.enabled:false}") boolean enabled) {
        this.tasks = tasks; this.mongo = mongo; this.cloudinary = cloudinary; this.enabled = enabled;
    }

    public void queue(List<String> publicIds, String reason) {
        if (publicIds == null) return;
        for (String publicId : publicIds) {
            if (!CloudinaryService.isManagedId(publicId)) continue;
            try {
                tasks.insert(MediaCleanupTask.builder().id(TokenSessionService.digest(publicId)).publicId(publicId)
                        .reason(reason).createdAt(Instant.now()).build());
            } catch (DuplicateKeyException e) {
                // Already queued; do not reset a completed task.
            } catch (DataAccessException e) {
                log.warn("Could not persist a media cleanup task; manual reconciliation may be needed");
            }
        }
    }

    public List<MediaCleanupTask> pending() { return tasks.findByCompletedFalse(PageRequest.of(0, 50)); }

    public void execute(String taskId) {
        if (!enabled) throw new ResourceConflictException("Cleanup ảnh đang tắt; cần bật MEDIA_CLEANUP_ENABLED có chủ ý");
        MediaCleanupTask task = tasks.findById(taskId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tác vụ cleanup"));
        if (task.isCompleted()) return;
        if (!CloudinaryService.isManagedId(task.getPublicId())) throw new ResourceConflictException("Ảnh không thuộc namespace quản lý");
        boolean referenced = mongo.exists(Query.query(Criteria.where("imagePublicIds").is(task.getPublicId())), Product.class)
                || mongo.exists(Query.query(Criteria.where("avatarPublicId").is(task.getPublicId())), User.class);
        if (referenced) throw new ResourceConflictException("Ảnh vẫn đang được sử dụng; không được xóa");
        cloudinary.destroyManagedImage(task.getPublicId());
        task.setCompleted(true);
        tasks.save(task);
    }
}
