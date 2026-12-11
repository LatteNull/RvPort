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
        if(SourceBaselineEligibility.preservesResults(source))return editing(workflow);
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
            if(importing)return stage;
            var status=assets && "RECOVERY_REQUIRED".equals(state)?ProjectOverviewResponse.WorkflowStageStatus.BLOCKED:
                    ProjectOverviewResponse.WorkflowStageStatus.PENDING;
            return new ProjectOverviewResponse.WorkflowStageResponse(stage.id(),status,code,null,null,
                    error.getMessage(),(String)error.details().get("messageEn"),stage.optional(),assets?null:false);
        }).toList();
        var unavailable=cn.rvport.backend.report.review.CurrentFixListResolver.forWorkspace(workflow.currentFixList(),source);
        return new ProjectOverviewResponse.WorkflowResponse("assets",stages,unavailable,null,workflow.validationContext());
    }

    private static boolean ownEditing(ProjectOverviewResponse.WorkflowStageResponse stage) {
        return ProjectWorkflowStatusService.AI_MIGRATION.equals(stage.id())
                && stage.status()==ProjectOverviewResponse.WorkflowStageStatus.RUNNING
                && "AI_MIGRATION_OWN_EDITING".equals(stage.reasonCode());
    }

    private static ProjectOverviewResponse.WorkflowResponse editing(ProjectOverviewResponse.WorkflowResponse workflow) {
        boolean migrating=workflow.stages().stream().anyMatch(SourceWorkflowGate::ownEditing);
        var error=SourceWorkspace.conflict("SOURCE_WORKSPACE_EDITING");
        var stages=workflow.stages().stream().map(stage->{
            if(!ProjectWorkflowStatusService.ASSETS.equals(stage.id()) && !ANALYSIS.contains(stage.id()) || ownEditing(stage))return stage;
            // 当前迁移由领域服务验证；未通过会话校验的运行不得由投影保留成 RUNNING。
            var status=ProjectWorkflowStatusService.AI_MIGRATION.equals(stage.id())
                    ?ProjectOverviewResponse.WorkflowStageStatus.PENDING:stage.status();
            String message=error.getMessage(), english=(String)error.details().get("messageEn");
            if(!migrating && ProjectWorkflowStatusService.MANUAL.equals(stage.id())) {
                message="源码编辑会话仍占用工作区，请查看修复进度或等待会话释放";
                english="A source editing session still holds the workspace; inspect repairs or wait for its release";
            }
            return new ProjectOverviewResponse.WorkflowStageResponse(stage.id(),status,"SOURCE_WORKSPACE_EDITING",
                    stage.analysisStatus(),stage.analysisComplete(),message,english,stage.optional(),false);
        }).toList();
        return new ProjectOverviewResponse.WorkflowResponse(migrating?ProjectWorkflowStatusService.AI_MIGRATION:ProjectWorkflowStatusService.MANUAL,
                stages,workflow.currentFixList(),workflow.reportReview(),workflow.validationContext());
    }
}
