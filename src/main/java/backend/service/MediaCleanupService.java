package backend.service;

import backend.exception.ResourceConflictException;
import backend.exception.ResourceNotFoundException;
import backend.model.MediaCleanupTask;
import backend.model.Product;
import backend.repository.MediaCleanupRepository;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.*;

@Service
public class MediaCleanupService {
    private final MediaCleanupRepository tasks;
    private final MongoTemplate mongo;
    private final CloudinaryService cloud;
    private final boolean enabled;
    public MediaCleanupService(MediaCleanupRepository tasks, MongoTemplate mongo, CloudinaryService cloud, boolean enabled) {
        this.tasks = tasks; this.mongo = mongo; this.cloud = cloud; this.enabled = enabled;
    }
    @org.springframework.beans.factory.annotation.Autowired
    public MediaCleanupService(MediaCleanupRepository tasks, MongoTemplate mongo, CloudinaryService cloud,
                               @Value("${app.media.cleanup.enabled:false}") String enabled) {
        this(tasks, mongo, cloud, Boolean.parseBoolean(enabled));
    }
    public void queue(Collection<String> ids, String reason) {
        if (!enabled || ids == null) return;
        for (String id : ids) if (CloudinaryService.isManagedId(id)) {
            String key = UUID.nameUUIDFromBytes((id + ":" + Objects.toString(reason, "")).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            tasks.findById(key).orElseGet(() -> tasks.save(MediaCleanupTask.builder().id(key).publicId(id).reason(reason).createdAt(Instant.now()).build()));
        }
    }
    public List<MediaCleanupTask> pending() { return enabled ? tasks.findAll().stream().filter(t -> !t.isCompleted()).toList() : List.of(); }
    public void execute(String taskId) {
        if (!enabled) throw new ResourceConflictException("Media cleanup is disabled");
        MediaCleanupTask task = tasks.findById(taskId).orElseThrow(() -> new ResourceNotFoundException("Cleanup task not found"));
        if (task.isCompleted()) return;
        if (!CloudinaryService.isManagedId(task.getPublicId())) throw new ResourceConflictException("Unmanaged image cannot be deleted");
        // Check current product references exactly; legacy products may only contain URLs.
        if (mongo.exists(Query.query(Criteria.where("imagePublicIds").is(task.getPublicId())), Product.class))
            throw new ResourceConflictException("Image is still referenced by a product");
        cloud.destroyManagedImage(task.getPublicId());
        task.setCompleted(true); tasks.save(task);
    }
}
