package backend.repository;

import backend.model.Category;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

@Repository
public interface CategoryRepository extends MongoRepository<Category, String> {
    boolean existsByNameKeyAndIdNot(String nameKey, String excludedId);
    @Query(value = "{ 'name': { '$regex': ?0, '$options': 'i' }, '_id': { '$ne': ?1 } }", exists = true)
    boolean existsByNormalizedNameExcludingId(String literalPattern, String excludedId);

    boolean existsBySubCategories_Id(String subCategoryId);
}
