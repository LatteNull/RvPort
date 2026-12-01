package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.web.ApiResponse;
import cn.rvport.backend.common.web.TraceIdFilter;
import cn.rvport.backend.security.RvPortUserPrincipal;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.io.IOException;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/projects/{projectId}/source-workspace/repair-sessions")
public class SourceManualRepairController {
    private final SourceManualRepairService repairs;
    public SourceManualRepairController(SourceManualRepairService repairs) { this.repairs=repairs; }
    public record BeginRequest(@NotBlank String expectedHeadCommit,@Positive long expectedWorkspaceVersion,UUID confirmationId) {
        @JsonAnySetter public void unknown(String name,Object value) { throw new IllegalArgumentException("SOURCE_REQUEST_INVALID"); }
    }
    public record EditRequest(@NotNull SourceManualEdits.Action action,@NotBlank String path,String content,String expectedContentHash,boolean expectedAbsent) {
        @JsonAnySetter public void unknown(String name,Object value) { throw new IllegalArgumentException("SOURCE_REQUEST_INVALID"); }
        SourceManualEdits.Edit edit() { return new SourceManualEdits.Edit(action,path,content,expectedContentHash,expectedAbsent); }
    }
    public record SaveRequest(@NotBlank String expectedHeadCommit,@Positive long expectedWorkspaceVersion,@NotBlank @Size(max=4096) String summary,
            @Size(max=4096) String summaryEn,@NotEmpty @Size(max=100) List<@NotNull @Valid EditRequest> operations) {
        @JsonAnySetter public void unknown(String name,Object value) { throw new IllegalArgumentException("SOURCE_REQUEST_INVALID"); }
    }
    @PostMapping
    public ResponseEntity<ApiResponse<Map<String,Object>>> begin(@AuthenticationPrincipal RvPortUserPrincipal actor,@PathVariable UUID projectId,
            @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody BeginRequest body,HttpServletRequest request) throws IOException {
        var result=repairs.begin(projectId,actor.id(),actor.superAdmin(),key,
                new SourceManualRepairService.Begin(body.expectedHeadCommit(),body.expectedWorkspaceVersion(),body.confirmationId()));
        return ResponseEntity.status(201).body(ApiResponse.ok(result,TraceIdFilter.currentTraceId(request)));
    }
    @PostMapping("/{sessionId}/commits")
    public ResponseEntity<ApiResponse<Map<String,Object>>> save(@AuthenticationPrincipal RvPortUserPrincipal actor,@PathVariable UUID projectId,
            @PathVariable UUID sessionId,@RequestHeader("Idempotency-Key") String key,@Valid @RequestBody SaveRequest body,HttpServletRequest request) throws IOException {
        var result=repairs.save(projectId,actor.id(),actor.superAdmin(),sessionId,key,
                new SourceManualRepairService.Save(body.expectedHeadCommit(),body.expectedWorkspaceVersion(),body.summary(),body.summaryEn(),
                        body.operations().stream().map(EditRequest::edit).toList()));
        return ResponseEntity.status("NO_CHANGES".equals(result.get("status"))?200:201).body(ApiResponse.ok(result,TraceIdFilter.currentTraceId(request)));
    }
    @PostMapping("/{sessionId}/abort")
    public ApiResponse<Map<String,Object>> abort(@AuthenticationPrincipal RvPortUserPrincipal actor,@PathVariable UUID projectId,
            @PathVariable UUID sessionId,@RequestHeader("Idempotency-Key") String key,HttpServletRequest request) {
        return ApiResponse.ok(repairs.abort(projectId,actor.id(),actor.superAdmin(),sessionId,key),TraceIdFilter.currentTraceId(request));
    }
}
