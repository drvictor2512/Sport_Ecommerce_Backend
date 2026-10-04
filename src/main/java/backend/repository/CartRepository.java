package backend.repository;

import backend.model.Cart;
import org.springframework.data.mongodb.repository.MongoRepository;

/** ID is the JWT subject; clients never choose a cart owner or a cart ID. */
public interface CartRepository extends MongoRepository<Cart, String> {}
