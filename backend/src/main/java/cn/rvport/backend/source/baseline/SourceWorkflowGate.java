package cn.rvport.backend.source.baseline;

import cn.rvport.backend.project.ProjectOverviewResponse;
import cn.rvport.backend.project.ProjectWorkflowStatusService;
import java.util.Map;
import java.util.Set;

/** 当前流程按源码资格投影；历史任务和产物不被更改。 */
public final class SourceWorkflowGate {
    private static final Set<String> ANALYSIS=Set.of(ProjectWorkflowStatusService.KB,ProjectWorkflowStatusService.DEPENDENCY,
            ProjectWorkflowStatusService.MEMORY_ORDER,ProjectWorkflowStatusService.FLOATING_POINT,ProjectWorkflowStatusService.REPORT,
            ProjectWorkflowStatusService.AI_MIGRATION,ProjectWorkflowStatusService.MANUAL);
    private SourceWorkflowGate() { }
    public static ProjectOverviewResponse.WorkflowResponse apply(ProjectOverviewResponse.WorkflowResponse workflow,Map<String,Object> source) {
        if("READY".equals(source.get("state")))return workflow;
        String state=java.util.Objects.toString(source.get("state"),"UNINITIALIZED");
        String code=switch(state) {
            case "EDITING" -> "SOURCE_WORKSPACE_EDITING";
            case "BASELINE_PENDING" -> "SOURCE_BASELINE_PENDING";
            case "RECOVERY_REQUIRED" -> "SOURCE_WORKSPACE_RECOVERY_REQUIRED";
            default -> "SOURCE_WORKSPACE_UNINITIALIZED";
        };
        var error=SourceWorkspace.conflict(code);
        var stages=workflow.stages().stream().map(stage->{
            boolean assets=ProjectWorkflowStatusService.ASSETS.equals(stage.id());
            if(!assets && !ANALYSIS.contains(stage.id()))return stage;
            boolean importing=assets && "UNINITIALIZED".equals(state)
                    && "SOURCE_IMPORT_RUNNING".equals(stage.reasonCode());
            boolean ownEditing="EDITING".equals(state) && ProjectWorkflowStatusService.AI_MIGRATION.equals(stage.id())
                    && stage.status()==ProjectOverviewResponse.WorkflowStageStatus.RUNNING
                    && "AI_MIGRATION_OWN_EDITING".equals(stage.reasonCode());
            if(importing || ownEditing)return stage;
            var status=assets && "RECOVERY_REQUIRED".equals(state)?ProjectOverviewResponse.WorkflowStageStatus.BLOCKED:
                    ProjectOverviewResponse.WorkflowStageStatus.PENDING;
            return new ProjectOverviewResponse.WorkflowStageResponse(stage.id(),status,code,null,null,
                    error.getMessage(),(String)error.details().get("messageEn"),stage.optional(),assets?null:false);
        }).toList();
        var previous=workflow.currentFixList();
        var unavailable=previous==null?null:new cn.rvport.backend.report.review.CurrentFixListResolver.Current(
                false,previous.reportId(),null,previous.draftVersion(),0,"REPORT_CONTEXT_CHANGED");
        return new ProjectOverviewResponse.WorkflowResponse("assets",stages,unavailable,null);
    }
}
