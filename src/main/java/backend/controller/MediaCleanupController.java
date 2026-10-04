package backend.controller;

import backend.dto.user.ApiResponse;
import backend.model.MediaCleanupTask;
import backend.service.MediaCleanupService;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/admin/media-cleanup")
public class MediaCleanupController {
    private final MediaCleanupService cleanup;
    public MediaCleanupController(MediaCleanupService cleanup) { this.cleanup = cleanup; }
    @GetMapping
    public ApiResponse<List<MediaCleanupTask>> pending() { return ApiResponse.success(cleanup.pending(), "Tác vụ cleanup đang chờ"); }
    @PostMapping("/{id}/execute")
    public ApiResponse<Void> execute(@PathVariable String id) {
        cleanup.execute(id);
        return ApiResponse.success(null, "Cleanup hoàn tất");
    }
}
