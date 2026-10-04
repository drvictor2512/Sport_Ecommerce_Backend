package backend.repository;

import backend.model.User;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.mongodb.repository.Query;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends MongoRepository<User, String>, UserStateRepository {
    @Query(value = "{ 'emailKey': ?0 }", exists = true)
    boolean existsByEmail(String canonicalEmail);

    List<User> findByFullNameContainingIgnoreCase(String fullName);

    @Query("{ 'emailKey': ?0 }")
    Optional<User> findByEmail(String canonicalEmail);
}
