package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.web.*;
import cn.rvport.backend.security.RvPortUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/projects/{projectId}/source-workspace/commits/{commit}/files")
public class SourceCommitFilesController {
    private final SourceCommitFiles files;
    public SourceCommitFilesController(SourceCommitFiles files) {this.files=files;}
    @GetMapping
    public ApiResponse<PageResponse<Map<String,Object>>> files(@AuthenticationPrincipal RvPortUserPrincipal actor,@PathVariable UUID projectId,
            @PathVariable String commit,@RequestParam(required=false) String parentKey,@RequestParam(required=false) String keyword,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="100") int pageSize,HttpServletRequest request) {
        return ApiResponse.ok(files.files(projectId,commit,actor.id(),actor.superAdmin(),parentKey,keyword,page,pageSize),TraceIdFilter.currentTraceId(request));
    }
    @GetMapping("/{fileKey}/context")
    public ApiResponse<Map<String,Object>> context(@AuthenticationPrincipal RvPortUserPrincipal actor,@PathVariable UUID projectId,
            @PathVariable String commit,@PathVariable String fileKey,@RequestParam(defaultValue="1") int startLine,
            @RequestParam(defaultValue="200") int lineCount,HttpServletRequest request) {
        return ApiResponse.ok(files.context(projectId,commit,fileKey,actor.id(),actor.superAdmin(),startLine,lineCount),TraceIdFilter.currentTraceId(request));
    }
}
