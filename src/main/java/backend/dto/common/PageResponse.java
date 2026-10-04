package backend.dto.common;

import org.springframework.data.domain.Page;
import java.util.List;

/** Stable API contract, rather than exposing Spring Data's PageImpl serialization. */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements,
                              int totalPages, boolean first, boolean last) {
    public static <T> PageResponse<T> from(Page<T> source) {
        return new PageResponse<>(List.copyOf(source.getContent()), source.getNumber(), source.getSize(),
                source.getTotalElements(), source.getTotalPages(), source.isFirst(), source.isLast());
    }
}
