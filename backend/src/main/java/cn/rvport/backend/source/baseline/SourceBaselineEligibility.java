package cn.rvport.backend.source.baseline;

import java.util.UUID;
import org.springframework.stereotype.Service;

/** 创建和执行共用的源码门禁。历史读取不调用此门禁。 */
@Service
public class SourceBaselineEligibility {
    /** 读取资格与执行门禁分开：仅领取编辑租约不会替换已确认基线。 */
    public static boolean preservesResults(java.util.Map<?,?> facts) {
        return "READY".equals(facts.get("state")) || "EDITING".equals(facts.get("state"))
                && facts.get("headCommit") instanceof String head && !head.isBlank()
                && head.equals(facts.get("baselineCommit"));
    }
    private final SourceWorkspaceRepository repository;
    public SourceBaselineEligibility(SourceWorkspaceRepository repository) { this.repository=repository; }

    public record Identity(UUID projectId, UUID sourceRevisionId, String baselineCommit, String headCommit, long baselineGeneration) { }

    public Identity requireReady(UUID project, UUID source) {
        var workspace=repository.find(project).orElseThrow(()->SourceWorkspace.conflict("SOURCE_WORKSPACE_UNINITIALIZED"));
        workspace.requireAnalysis(source);
        return identity(workspace);
    }

    public Identity lockAndRequireReady(UUID project, UUID source) {
        repository.lockProject(project);
        return requireReady(project,source);
    }

    /** workspaceVersion 可因编辑后放弃而增加；固定 head/base/generation 不变时原任务可恢复。 */
    public void requireUnchanged(Identity expected) {
        if(expected==null) throw SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED");
        var current=requireReady(expected.projectId(),expected.sourceRevisionId());
        if(!current.equals(expected)) throw SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED");
    }

    public static Identity identity(SourceWorkspace workspace) {
        return new Identity(workspace.projectId(),workspace.baselineRevisionId(),workspace.baselineCommit(),workspace.headCommit(),workspace.baselineGeneration());
    }

    public cn.rvport.backend.workflow.StagePrerequisiteResponse readiness(UUID project,UUID source) {
        var workspace=repository.find(project).orElse(null);
        String reason=workspace==null?"SOURCE_WORKSPACE_UNINITIALIZED":workspace.blocker();
        if(workspace!=null && reason==null && !workspace.baselineRevisionId().equals(source))reason="SOURCE_INPUT_SUPERSEDED";
        var details=new java.util.LinkedHashMap<String,Object>();details.put("state",workspace==null?"UNINITIALIZED":workspace.state().name());
        details.put("workspaceVersion",workspace==null?null:workspace.version());details.put("baselineGeneration",workspace==null?null:workspace.baselineGeneration());
        if(reason!=null) {var error=SourceWorkspace.conflict(reason);details.put("message",error.getMessage());details.put("messageEn",error.details().get("messageEn"));}
        return new cn.rvport.backend.workflow.StagePrerequisiteResponse("SOURCE_BASELINE",reason==null?cn.rvport.backend.workflow.StagePrerequisiteStatus.SATISFIED:
                cn.rvport.backend.workflow.StagePrerequisiteStatus.UNAVAILABLE,workspace==null?null:workspace.baselineRevisionId(),reason,details,true);
    }
}
