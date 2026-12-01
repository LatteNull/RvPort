package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.web.ApiResponse;
import cn.rvport.backend.common.web.TraceIdFilter;
import cn.rvport.backend.security.RvPortUserPrincipal;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/projects/{projectId}/source-workspace/analysis-chains/{chainId}")
public class SourceAnalysisChainController {
    private final SourceAnalysisChainService chains;
    public SourceAnalysisChainController(SourceAnalysisChainService chains) {this.chains=chains;}
    public record ResumeRequest(@Positive long expectedChainVersion) {
        @JsonAnySetter public void unknown(String name,Object value) {throw new IllegalArgumentException("SOURCE_REQUEST_INVALID");}
    }
    @GetMapping
    public ApiResponse<Map<String,Object>> get(@AuthenticationPrincipal RvPortUserPrincipal actor,@PathVariable UUID projectId,@PathVariable UUID chainId,HttpServletRequest request) {
        return ApiResponse.ok(chains.get(projectId,chainId,actor.id(),actor.superAdmin()),TraceIdFilter.currentTraceId(request));
    }
    @PostMapping("/resume")
    public ApiResponse<Map<String,Object>> resume(@AuthenticationPrincipal RvPortUserPrincipal actor,@PathVariable UUID projectId,@PathVariable UUID chainId,
            @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody ResumeRequest body,HttpServletRequest request) {
        return ApiResponse.ok(chains.resume(projectId,chainId,actor.id(),actor.superAdmin(),body.expectedChainVersion(),key),TraceIdFilter.currentTraceId(request));
    }
}
