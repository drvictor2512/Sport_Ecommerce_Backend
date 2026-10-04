package backend.repository;

import backend.model.MediaCleanupTask;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;

public interface MediaCleanupRepository extends MongoRepository<MediaCleanupTask, String> {
    List<MediaCleanupTask> findByCompletedFalse(Pageable pageable);
}
