package backend.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.TYPE_USE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

@Documented
@Constraint(validatedBy = NonEmptyFileValidator.class)
@Target({FIELD, TYPE_USE})
@Retention(RUNTIME)
public @interface NonEmptyFile {
    String message() default "File ảnh không được rỗng";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
