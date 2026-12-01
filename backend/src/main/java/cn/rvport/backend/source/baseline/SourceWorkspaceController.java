package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.web.ApiResponse;
import cn.rvport.backend.common.web.TraceIdFilter;
import cn.rvport.backend.security.RvPortUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class SourceWorkspaceController {
    private final SourceWorkspaceQueryService queries;
    private final SourceInitializationService initialization;
    public SourceWorkspaceController(SourceWorkspaceQueryService queries,SourceInitializationService initialization) { this.queries=queries;this.initialization=initialization; }

    public record InitializeRequest(@jakarta.validation.constraints.NotNull UUID expectedSourceRevisionId) {
        @com.fasterxml.jackson.annotation.JsonAnySetter public void unknown(String name,Object value) { throw new IllegalArgumentException("SOURCE_REQUEST_INVALID"); }
    }
    @PostMapping("/api/projects/{projectId}/source-workspace/initialize")
    public ApiResponse<Map<String,Object>> initialize(@AuthenticationPrincipal RvPortUserPrincipal principal,@PathVariable UUID projectId,
            @jakarta.validation.Valid @RequestBody InitializeRequest body,@RequestHeader("Idempotency-Key") String key,HttpServletRequest request)
            throws java.io.IOException,InterruptedException {
        return ApiResponse.ok(initialization.initialize(projectId,body.expectedSourceRevisionId(),key,principal.id(),principal.superAdmin()),TraceIdFilter.currentTraceId(request));
    }

    @GetMapping("/api/projects/{projectId}/source-workspace")
    public ApiResponse<Map<String,Object>> summary(@AuthenticationPrincipal RvPortUserPrincipal principal,
            @PathVariable UUID projectId,HttpServletRequest request) {
        return ApiResponse.ok(queries.summary(projectId,principal.id(),principal.superAdmin()),TraceIdFilter.currentTraceId(request));
    }

    @GetMapping("/api/projects/{projectId}/source-workspace/commits")
    public ApiResponse<SourceWorkspaceQueryService.CommitPage> commits(@AuthenticationPrincipal RvPortUserPrincipal principal,
            @PathVariable UUID projectId,@RequestParam(required=false) String cursor,@RequestParam(defaultValue="20") int limit,HttpServletRequest request) {
        return ApiResponse.ok(queries.commits(projectId,principal.id(),principal.superAdmin(),cursor,limit),TraceIdFilter.currentTraceId(request));
    }
}
