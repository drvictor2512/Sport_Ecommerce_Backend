package backend.repository;

import backend.util.CatalogText;
import org.bson.BsonRegularExpression;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.data.mongodb.util.json.ParameterBindingDocumentCodec;

import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CatalogQueryTest {
    private final ParameterBindingDocumentCodec codec = new ParameterBindingDocumentCodec();

    @Test
    void categoryQueryBindsLiteralPatternAndExcludedId() throws Exception {
        Query annotation = CategoryRepository.class.getMethod("existsByNormalizedNameExcludingId", String.class, String.class)
                .getAnnotation(Query.class);
        String pattern = CatalogText.exactTrimmedRegex("Sports.*");
        assertThat(annotation.exists()).isTrue();
        Document document = codec.decode(annotation.value(), pattern, "category-id");
        assertThat(document).containsOnlyKeys("name", "_id");
        assertThat(document.get("name", BsonRegularExpression.class)).isEqualTo(new BsonRegularExpression(pattern, "i"));
        assertThat(document.get("_id", Document.class)).containsEntry("$ne", "category-id");
    }

    @Test
    void couponQuerySupportsCreateWithNullExcludedId() throws Exception {
        Query annotation = CouponRepository.class.getMethod("existsByNormalizedCodeExcludingId", String.class, String.class)
                .getAnnotation(Query.class);
        String pattern = CatalogText.exactTrimmedRegex("SALE10");
        Document document = codec.decode(annotation.value(), pattern, null);
        assertThat(annotation.exists()).isTrue();
        assertThat(document.get("_id", Document.class)).containsEntry("$ne", null);
        assertThat(document.get("code", BsonRegularExpression.class)).isEqualTo(new BsonRegularExpression(pattern, "i"));
    }

    @Test
    void couponLookupUsesTheSamePatternAndNoIdExclusion() throws Exception {
        Query annotation = CouponRepository.class.getMethod("findByNormalizedCode", String.class, Pageable.class)
                .getAnnotation(Query.class);
        String pattern = CatalogText.exactTrimmedRegex("SALE10");
        Document document = codec.decode(annotation.value(), pattern);
        assertThat(document).containsOnlyKeys("code");
        assertThat(document.get("code", BsonRegularExpression.class)).isEqualTo(new BsonRegularExpression(pattern, "i"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"sale10", " SALE10 ", "\tSale10\r\n", "\u0001sale10\u0002"})
    void literalPatternMatchesLegacyTrimAndCaseVariants(String stored) {
        assertThat(literalPattern("SALE10").matcher(stored).matches()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"XSALE10", "SALE10X", "SALE 10", "SALE10\nX", "SALE10\u2003"})
    void patternDoesNotMatchSubstringOrDifferentInternalCharacters(String stored) {
        assertThat(literalPattern("SALE10").matcher(stored).matches()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {".*", "SALE[10]", "A+B?", "a\\Eb", "{'$ne':null}"})
    void regexAndQueryCharactersAreAlwaysLiteral(String value) {
        Pattern pattern = literalPattern(value);
        assertThat(pattern.matcher(" " + value + " ").matches()).isTrue();
        assertThat(pattern.matcher("different-value").matches()).isFalse();
        Document document = codec.decode("{'code': {'$regex': ?0, '$options': 'i'}}", CatalogText.exactTrimmedRegex(value));
        assertThat(document).containsOnlyKeys("code");
        assertThat(document.get("code", BsonRegularExpression.class))
                .isEqualTo(new BsonRegularExpression(CatalogText.exactTrimmedRegex(value), "i"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\n", "\u2003"})
    void normalizersRejectBlankInput(String value) {
        assertThrows(IllegalArgumentException.class, () -> CatalogText.categoryName(value));
        assertThrows(IllegalArgumentException.class, () -> CatalogText.couponCode(value));
    }

    @Test
    void categoryNormalizationDoesNotFoldAccentsOrInternalSpaces() {
        assertThat(CatalogText.categoryName("  Vợt  tennis  ")).isEqualTo("Vợt  tennis");
        assertThat(literalPattern("Vợt  tennis").matcher("Vot  tennis").matches()).isFalse();
        assertThat(literalPattern("Vợt  tennis").matcher("Vợt tennis").matches()).isFalse();
    }

    private Pattern literalPattern(String value) {
        return Pattern.compile(CatalogText.exactTrimmedRegex(value), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }
}
