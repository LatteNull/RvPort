package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.web.ApiResponse;
import cn.rvport.backend.common.web.TraceIdFilter;
import cn.rvport.backend.kb.KbScanScope;
import cn.rvport.backend.security.RvPortUserPrincipal;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class SourceBaselineController {
    private final SourceBaselineConfirmationService confirmations;
    public SourceBaselineController(SourceBaselineConfirmationService confirmations) {this.confirmations=confirmations;}
    public record ScanOptions(String ruleVersion,String language,String sourceArch,@Valid KbScanScope scanScope,List<String> excludePaths) {
        @JsonAnySetter public void unknown(String name,Object value) {throw new IllegalArgumentException("SOURCE_REQUEST_INVALID");}
    }
    public record ConfirmRequest(@NotBlank String expectedHeadCommit,@NotBlank String expectedBaselineCommit,@Positive long expectedWorkspaceVersion,
            @NotNull SourceBaselineConfirmationService.Mode afterConfirm,@Valid ScanOptions scanOptions) {
        @JsonAnySetter public void unknown(String name,Object value) {throw new IllegalArgumentException("SOURCE_REQUEST_INVALID");}
    }
    @PostMapping("/api/projects/{projectId}/source-workspace/baseline-confirmations")
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public ApiResponse<Map<String,Object>> confirm(@AuthenticationPrincipal RvPortUserPrincipal actor,@PathVariable UUID projectId,
            @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody ConfirmRequest body,HttpServletRequest request) {
        var options=body.scanOptions();
        return ApiResponse.ok(confirmations.confirm(projectId,actor.id(),actor.superAdmin(),key,new SourceBaselineConfirmationService.Request(
                body.expectedHeadCommit(),body.expectedBaselineCommit(),body.expectedWorkspaceVersion(),body.afterConfirm(),options==null?null:
                new SourceBaselineConfirmationService.ScanOptions(options.ruleVersion(),options.language(),options.sourceArch(),options.scanScope(),options.excludePaths()))),
                TraceIdFilter.currentTraceId(request));
    }
}
