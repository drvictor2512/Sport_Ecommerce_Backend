package backend.repository;

import backend.model.MediaCleanupTask;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface MediaCleanupRepository extends MongoRepository<MediaCleanupTask, String> {}
