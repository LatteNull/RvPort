package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.web.*;
import cn.rvport.backend.security.RvPortUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/projects/{projectId}/source-workspace/diff")
public class SourceCommitDiffController {
    private final SourceCommitDiffService diff;
    public SourceCommitDiffController(SourceCommitDiffService diff) {this.diff=diff;}
    @GetMapping
    public ApiResponse<Map<String,Object>> files(@AuthenticationPrincipal RvPortUserPrincipal actor,@PathVariable UUID projectId,
            @RequestParam String baseCommit,@RequestParam String targetCommit,@RequestParam(required=false) String cursor,
            @RequestParam(defaultValue="100") int limit,HttpServletRequest request) {
        return ApiResponse.ok(diff.list(projectId,baseCommit,targetCommit,actor.id(),actor.superAdmin(),cursor,limit),TraceIdFilter.currentTraceId(request));
    }
    @GetMapping("/{diffFileKey}")
    public ApiResponse<Map<String,Object>> hunks(@AuthenticationPrincipal RvPortUserPrincipal actor,@PathVariable UUID projectId,@PathVariable String diffFileKey,
            @RequestParam String baseCommit,@RequestParam String targetCommit,@RequestParam(required=false) String cursor,
            @RequestParam(defaultValue="2000") int limit,HttpServletRequest request) {
        return ApiResponse.ok(diff.hunks(projectId,baseCommit,targetCommit,diffFileKey,actor.id(),actor.superAdmin(),cursor,limit),TraceIdFilter.currentTraceId(request));
    }
}
