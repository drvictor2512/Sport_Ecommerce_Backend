package backend.util;

import java.util.Locale;
import java.util.regex.Pattern;
import java.text.Normalizer;

public final class CatalogText {
    private CatalogText() {
    }

    public static String categoryName(String value) {
        return Normalizer.normalize(requireTrimmed(value, "Tên danh mục không được để trống"), Normalizer.Form.NFC);
    }

    public static String categoryKey(String value) {
        return Normalizer.normalize(categoryName(value).toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
    }

    public static String couponCode(String value) {
        String code = requireTrimmed(value, "Mã giảm giá không được để trống");
        if (!code.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("Code chỉ gồm chữ ASCII, số, dấu - hoặc _, tối đa 64 ký tự");
        }
        return code.toUpperCase(Locale.ROOT);
    }

    public static String exactTrimmedRegex(String normalized) {
        // Match only the edge characters String.trim() removes; treat the value literally.
        return "\\A[\\x00-\\x20]*" + Pattern.quote(normalized) + "[\\x00-\\x20]*\\z";
    }

    private static String requireTrimmed(String value, String message) {
        if (value == null || value.trim().isBlank()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }
}
