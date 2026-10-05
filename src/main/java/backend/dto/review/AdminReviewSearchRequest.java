package backend.dto.review;

import backend.model.ReviewStatus;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class AdminReviewSearchRequest extends ReviewSearchRequest {
    private ReviewStatus status;
    private boolean includeDeleted = true;
}
