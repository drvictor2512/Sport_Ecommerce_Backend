package backend.service;

import backend.dto.common.PageResponse;
import backend.dto.user.AdminAccountDTO;
import backend.dto.user.AdminAccountSearchRequest;
import backend.model.User;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.regex.Pattern;

@Service
public class AdminAccountQueryService {
    private final MongoTemplate mongo;
    private final Validator validator;

    public AdminAccountQueryService(MongoTemplate mongo, Validator validator) {
        this.mongo = mongo;
        this.validator = validator;
    }

    public PageResponse<AdminAccountDTO> list(AdminAccountSearchRequest request) {
        if (request == null) throw new IllegalArgumentException("Thiếu thông số tìm kiếm tài khoản");
        var violations = validator.validate(request);
        if (!violations.isEmpty()) throw new ConstraintViolationException(violations);
        var pageable = request.toPageable();
        Query filter = new Query().maxTime(Duration.ofSeconds(3));
        if (request.getKeyword() != null && !request.getKeyword().isBlank()) {
            String keyword = Pattern.quote(request.getKeyword().trim());
            filter.addCriteria(new Criteria().orOperator(Criteria.where("fullName").regex(keyword, "i"),
                    Criteria.where("email").regex(keyword, "i")));
        }
        if (request.getRole() != null) filter.addCriteria(Criteria.where("role").is(request.getRole()));
        if (request.getStatus() != null) filter.addCriteria(Criteria.where("status").is(request.getStatus()));
        if (request.getLocked() != null)
            filter.addCriteria(request.getLocked() ? Criteria.where("locked").is(true)
                    : Criteria.where("locked").ne(true));

        long total = mongo.count(filter, User.class);
        Query page = Query.of(filter).with(pageable);
        // Load only list fields, excluding passwords and OTP/session data.
        page.fields().include("id").include("fullName").include("email").include("role").include("status")
                .include("locked").include("createdAt").include("lastLogin");
        var accounts = mongo.find(page, User.class).stream().map(AdminAccountDTO::from).toList();
        return PageResponse.from(new PageImpl<>(accounts, pageable, total));
    }
}
