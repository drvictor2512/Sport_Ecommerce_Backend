package backend.repository;

import backend.model.User;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends MongoRepository<User, String>, UserStateRepository {
    boolean existsByEmail(String email);

    List<User> findByFullNameContainingIgnoreCase(String fullName);

    Optional<User> findByEmail(String email);
}
