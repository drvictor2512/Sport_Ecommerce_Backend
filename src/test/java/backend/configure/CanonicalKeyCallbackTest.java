package backend.configure;

import backend.model.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class CanonicalKeyCallbackTest {
    private final CanonicalKeyCallback callback = new CanonicalKeyCallback();
    @Test void userEmailIsCanonicalizedBeforeSaveWithoutTouchingPassword() {
        User user = User.builder().email(" Student@Example.com ").password("unchanged").build();
        callback.onBeforeConvert(user, "users");
        assertThat(user.getEmailKey()).isEqualTo("student@example.com"); assertThat(user.getPassword()).isEqualTo("unchanged");
    }
    @Test void composedAndDecomposedCategoryNamesHaveTheSameKey() {
        Category one = Category.builder().name(" Café ").build(), two = Category.builder().name("CAFE\u0301").build();
        callback.onBeforeConvert(one, "categories"); callback.onBeforeConvert(two, "categories");
        assertThat(one.getNameKey()).isEqualTo(two.getNameKey());
    }
    @Test void couponKeyUsesAsciiPolicy() {
        Coupon coupon = Coupon.builder().code(" sale_10-20 ").build(); callback.onBeforeConvert(coupon, "coupons");
        assertThat(coupon.getCodeKey()).isEqualTo("SALE_10-20");
        assertThatThrownBy(() -> callback.onBeforeConvert(Coupon.builder().code("SALE.*").build(), "coupons"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
