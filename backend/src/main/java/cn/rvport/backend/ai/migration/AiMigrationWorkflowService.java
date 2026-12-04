package cn.rvport.backend.ai.migration;

import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.project.ProjectOverviewResponse.WorkflowStageResponse;
import cn.rvport.backend.project.ProjectOverviewResponse.WorkflowStageStatus;
import cn.rvport.backend.source.baseline.SourceWorkspace;
import cn.rvport.backend.source.baseline.SourceWorkspaceRepository;
import cn.rvport.backend.task.TaskStatus;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** overview 的只读迁移事实，不改变执行器、任务终态或项目提交。 */
@Service
public class AiMigrationWorkflowService {
    private final SourceWorkspaceRepository workspaces;
    private final AiMigrationReportSource reports;
    private final AiMigrationWorkflowRepository runs;
    private final cn.rvport.backend.modelprofile.ModelProfileService models;
    public AiMigrationWorkflowService(SourceWorkspaceRepository workspaces,AiMigrationReportSource reports,AiMigrationWorkflowRepository runs,
            cn.rvport.backend.modelprofile.ModelProfileService models) {
        this.workspaces=workspaces;this.reports=reports;this.runs=runs;this.models=models;
    }
    public WorkflowStageResponse current(UUID project,UUID actor) {
        var workspace=workspaces.find(project).orElse(null);
        if(workspace==null || !workspace.canAnalyze()) {
            if(workspace!=null && workspace.state()==SourceWorkspace.State.EDITING && ownCurrentEditing(project))
                return stage(WorkflowStageStatus.RUNNING,"AI_MIGRATION_OWN_EDITING",false,"本轮迁移正在编辑源码","The current migration is editing source");
            String code=workspace==null?"SOURCE_WORKSPACE_UNINITIALIZED":workspace.blocker();
            var error=SourceWorkspace.conflict(code);
            return stage(WorkflowStageStatus.PENDING,code,false,error.getMessage(),(String)error.details().get("messageEn"));
        }
        AiMigrationReportSource.CurrentReport report;
        try { report=reports.eligible(project).orElse(null); }
        catch(ApiException error) {
            if(!"AI_MIGRATION_REPORT_STALE".equals(error.code()))throw error;
            return unavailable(project,false);
        }
        if(report==null)return stage(WorkflowStageStatus.PENDING,"AI_MIGRATION_REPORT_REQUIRED",false,
                "请先生成当前源码的评估报告","Generate an assessment report for the current source first");
        boolean canStart=report.projectableCount()>0 && configured(actor);
        var current=runs.current(project,report);
        if(current.isEmpty())return unavailable(project,canStart);
        var status=TaskStatus.valueOf(current.get());
        return switch(status) {
            case PENDING,QUEUED,RUNNING -> stage(WorkflowStageStatus.RUNNING,"AI_MIGRATION_RUNNING",false,"本轮迁移正在执行","The current migration is running");
            case SUCCEEDED -> stage(WorkflowStageStatus.DONE,"AI_MIGRATION_READY",canStart,"本轮迁移执行完成，请查看逐项结果","The current migration finished; inspect the individual results");
            default -> stage(WorkflowStageStatus.BLOCKED,"AI_MIGRATION_"+status.name(),canStart,"本轮迁移未成功，请查看任务详情","The current migration did not succeed; inspect task details");
        };
    }
    private boolean configured(UUID actor) {
        if(actor==null)return false;
        try {
            models.resolveAgentForStage(cn.rvport.backend.modelprofile.ModelProfileStage.AI_MIGRATION,actor);
            return true;
        } catch(ApiException error) {
            if(java.util.Set.of("MODEL_ASSIGNMENT_MISSING","MODEL_ASSIGNMENT_PROFILE_DISABLED","MODEL_ASSIGNMENT_AGENT_DISABLED","MODEL_CONFIGURATION_USER_UNAVAILABLE").contains(error.code()))return false;
            throw error;
        }
    }
    private boolean ownCurrentEditing(UUID project) {
        try {
            return reports.eligible(project).filter(report->runs.ownEditing(project,report)).isPresent();
        } catch(ApiException error) {
            if(!"AI_MIGRATION_REPORT_STALE".equals(error.code()))throw error;
            return false;
        }
    }
    private WorkflowStageResponse unavailable(UUID project,boolean canStart) {
        var known=runs.latestIdentityKnown(project);
        if(known.isEmpty())return stage(WorkflowStageStatus.PENDING,"AI_MIGRATION_MISSING",canStart,
                "当前输入尚未执行迁移","Migration has not run for the current input");
        return known.get()?stage(WorkflowStageStatus.PENDING,"AI_MIGRATION_CONTEXT_CHANGED",canStart,
                "迁移输入已变化，请根据当前报告重新判断修复需求","Migration input has changed; review repair needs using the current report"):
                stage(WorkflowStageStatus.PENDING,"AI_MIGRATION_INPUT_IDENTITY_UNAVAILABLE",canStart,
                        "无法确认历史迁移的输入身份，请使用当前有效报告","The historical migration input cannot be verified; use a current valid report");
    }
    private WorkflowStageResponse stage(WorkflowStageStatus status,String reason,boolean canStart,String zh,String en) {
        return new WorkflowStageResponse("ai-migration",status,reason,null,null,zh,en,false,canStart);
    }
}
