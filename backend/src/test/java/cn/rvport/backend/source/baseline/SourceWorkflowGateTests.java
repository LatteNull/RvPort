package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import cn.rvport.backend.project.ProjectOverviewResponse;
import java.util.*;
import org.junit.jupiter.api.Test;

class SourceWorkflowGateTests {
    @Test void unstableSourceRecommendsAssetsAndDisablesOnlyAnalysisStartsWithoutRewritingHistory() {
        var stages=List.of("report","kb","rv-dependency-analysis","memory-order-analysis","floating-point-analysis","build","test","assets").stream()
                .map(id->new ProjectOverviewResponse.WorkflowStageResponse(id,ProjectOverviewResponse.WorkflowStageStatus.DONE,"DONE","COMPLETE",true,"完成","Complete",false,true)).toList();
        var workflow=new ProjectOverviewResponse.WorkflowResponse("report",stages);
        for(String state:List.of("UNINITIALIZED","EDITING","BASELINE_PENDING","RECOVERY_REQUIRED")) {
            var result=SourceWorkflowGate.apply(workflow,Map.of("state",state));assertThat(result.recommendedStageId()).isEqualTo("assets");
            assertThat(result.stages()).extracting(ProjectOverviewResponse.WorkflowStageResponse::id).containsExactlyElementsOf(stages.stream().map(ProjectOverviewResponse.WorkflowStageResponse::id).toList());
            for(var stage:result.stages()) {
                assertThat(stage.status()).isEqualTo(ProjectOverviewResponse.WorkflowStageStatus.DONE);assertThat(stage.analysisComplete()).isTrue();
                assertThat(stage.canStart()).isEqualTo(Set.of("build","test","assets").contains(stage.id()));
            }
        }
        assertThat(SourceWorkflowGate.apply(workflow,Map.of("state","READY"))).isSameAs(workflow);
    }
}
