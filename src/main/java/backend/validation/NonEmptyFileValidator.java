package backend.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.springframework.web.multipart.MultipartFile;

public class NonEmptyFileValidator implements ConstraintValidator<NonEmptyFile, MultipartFile> {
    @Override
    public boolean isValid(MultipartFile file, ConstraintValidatorContext context) {
        // Omission is valid for optional avatar/update images; @NotNull handles required elements.
        return file == null || !file.isEmpty();
    }
}
