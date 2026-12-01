package cn.rvport.backend.source.baseline;

import cn.rvport.backend.project.ProjectOverviewResponse;
import cn.rvport.backend.project.ProjectWorkflowStatusService;
import java.util.Map;
import java.util.Set;

/** 基线门禁只覆盖新的执行资格；原阶段结果、运行状态和排列顺序保持可观察。 */
public final class SourceWorkflowGate {
    private static final Set<String> ANALYSIS=Set.of(ProjectWorkflowStatusService.KB,ProjectWorkflowStatusService.DEPENDENCY,
            ProjectWorkflowStatusService.MEMORY_ORDER,ProjectWorkflowStatusService.FLOATING_POINT,ProjectWorkflowStatusService.REPORT);
    private SourceWorkflowGate() { }
    public static ProjectOverviewResponse.WorkflowResponse apply(ProjectOverviewResponse.WorkflowResponse workflow,Map<String,Object> source) {
        if("READY".equals(source.get("state")))return workflow;
        var stages=workflow.stages().stream().map(stage->ANALYSIS.contains(stage.id())
                ?new ProjectOverviewResponse.WorkflowStageResponse(stage.id(),stage.status(),stage.reasonCode(),stage.analysisStatus(),stage.analysisComplete(),
                        stage.message(),stage.messageEn(),stage.optional(),false):stage).toList();
        return new ProjectOverviewResponse.WorkflowResponse("assets",stages,workflow.currentFixList(),workflow.reportReview());
    }
}
