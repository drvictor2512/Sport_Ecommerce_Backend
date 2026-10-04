package backend.repository;

import backend.model.AuthSession;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface AuthSessionRepository extends MongoRepository<AuthSession, String>, AuthSessionStateRepository {}
