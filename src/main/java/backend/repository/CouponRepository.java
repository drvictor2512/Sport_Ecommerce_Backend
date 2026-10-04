package backend.repository;

import backend.model.Coupon;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CouponRepository extends MongoRepository<Coupon, String> {
    java.util.Optional<Coupon> findByCodeKey(String codeKey);
    boolean existsByCodeKeyAndIdNot(String codeKey, String excludedId);
    @Query(value = "{ 'code': { '$regex': ?0, '$options': 'i' }, '_id': { '$ne': ?1 } }", exists = true)
    boolean existsByNormalizedCodeExcludingId(String literalPattern, String excludedId);

    @Query("{ 'code': { '$regex': ?0, '$options': 'i' } }")
    List<Coupon> findByNormalizedCode(String literalPattern, Pageable pageable);
}

