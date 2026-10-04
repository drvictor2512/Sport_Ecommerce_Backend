package backend.util;

import java.util.Locale;

public final class AccountText {
    private AccountText() {}

    public static String emailInput(String value) {
        return value == null ? null : value.trim().toLowerCase(Locale.ROOT);
    }

    public static String emailKey(String value) {
        String key = emailInput(value);
        if (key == null || key.isBlank() || key.length() > 254) {
            throw new IllegalArgumentException("Email không hợp lệ");
        }
        return key;
    }
}
