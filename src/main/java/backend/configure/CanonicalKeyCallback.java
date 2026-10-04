package backend.configure;

import backend.model.*;
import backend.util.*;
import org.springframework.data.mongodb.core.mapping.event.BeforeConvertCallback;
import org.springframework.stereotype.Component;

@Component
public class CanonicalKeyCallback implements BeforeConvertCallback<Object> {
    @Override
    public Object onBeforeConvert(Object entity, String collection) {
        if (entity instanceof User user) {
            user.setEmail(AccountText.emailKey(user.getEmail()));
            user.setEmailKey(user.getEmail());
        } else if (entity instanceof Category category) {
            category.setName(CatalogText.categoryName(category.getName()));
            category.setNameKey(CatalogText.categoryKey(category.getName()));
        } else if (entity instanceof Coupon coupon) {
            coupon.setCode(CatalogText.couponCode(coupon.getCode()));
            coupon.setCodeKey(coupon.getCode());
        }
        return entity;
    }
}
