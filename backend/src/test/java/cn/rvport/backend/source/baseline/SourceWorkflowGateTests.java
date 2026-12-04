package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import cn.rvport.backend.project.ProjectOverviewResponse.*;
import cn.rvport.backend.report.review.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class SourceWorkflowGateTests {
    @Test void pendingSourceProjectsCurrentStagesButPreservesHistoricalFactsAndValidation() {
        var stages=List.of("project","env","assets","kb","rv-dependency-analysis","memory-order-analysis",
                "floating-point-analysis","report","ai-migration","manual","build","test").stream()
                .map(id->new WorkflowStageResponse(id,WorkflowStageStatus.DONE,"READY","COMPLETE",true,"完成","Complete",false,true)).toList();
        var list=new CurrentFixListResolver.Current(true,UUID.randomUUID(),UUID.randomUUID(),3L,8,"CONFIRMED_WITH_ITEMS");
        var review=new ReportWorkflowSummary(ReportWorkflowSummary.State.CONFIRMED_WITH_ITEMS,list.reportId(),null,"CONFIRMED_WITH_ITEMS",0L,8L);
        var workflow=new WorkflowResponse("manual",stages,list,review);
        for(String state:List.of("UNINITIALIZED","EDITING","BASELINE_PENDING","RECOVERY_REQUIRED")) {
            var result=SourceWorkflowGate.apply(workflow,Map.of("state",state));
            assertThat(result.recommendedStageId()).isEqualTo("assets");
            assertThat(result.stages()).extracting(WorkflowStageResponse::id).containsExactlyElementsOf(stages.stream().map(WorkflowStageResponse::id).toList());
            for(var stage:result.stages()) {
                if(Set.of("project","env","build","test").contains(stage.id())) {
                    assertThat(stage.status()).isEqualTo(WorkflowStageStatus.DONE);
                    assertThat(stage.canStart()).isTrue();continue;
                }
                assertThat(stage.status()).isEqualTo(stage.id().equals("assets") && state.equals("RECOVERY_REQUIRED")?
                        WorkflowStageStatus.BLOCKED:WorkflowStageStatus.PENDING);
                assertThat(stage.canStart()).isEqualTo(stage.id().equals("assets")?null:false);
                assertThat(stage.analysisStatus()).isNull();assertThat(stage.analysisComplete()).isNull();
                assertThat(stage.reasonCode()).startsWith("SOURCE_");
                assertThat(stage.message()).isNotBlank();assertThat(stage.messageEn()).isNotBlank();
            }
            assertThat(result.currentFixList().available()).isFalse();
            assertThat(result.currentFixList().reportId()).isEqualTo(list.reportId());
            assertThat(result.currentFixList().confirmationId()).isNull();
            assertThat(result.reportReview()).isNull();
        }
        assertThat(workflow.currentFixList()).isEqualTo(list);
        assertThat(workflow.stages()).allMatch(stage->stage.status()==WorkflowStageStatus.DONE);
        assertThat(SourceWorkflowGate.apply(workflow,Map.of("state","READY"))).isSameAs(workflow);
    }
    @Test void onlyVerifiedOwnEditingAndInitialImportKeepRunning() {
        var imported=new WorkflowStageResponse("assets",WorkflowStageStatus.RUNNING,"SOURCE_IMPORT_RUNNING");
        var own=new WorkflowStageResponse("ai-migration",WorkflowStageStatus.RUNNING,"AI_MIGRATION_OWN_EDITING",null,null,"迁移中","Running",false,false);
        var workflow=new WorkflowResponse("report",List.of(imported,own));
        assertThat(SourceWorkflowGate.apply(workflow,Map.of()).stages().getFirst()).isEqualTo(imported);
        var editing=SourceWorkflowGate.apply(workflow,Map.of("state","EDITING"));
        assertThat(editing.stages().getFirst().status()).isEqualTo(WorkflowStageStatus.PENDING);
        assertThat(editing.stages().getLast()).isEqualTo(own);
        assertThat(editing.currentFixList()).isNull();
        for(var candidate:List.of(new WorkflowStageResponse("ai-migration",WorkflowStageStatus.RUNNING,"AI_MIGRATION_RUNNING"),
                new WorkflowStageResponse("ai-migration",WorkflowStageStatus.DONE,"AI_MIGRATION_OWN_EDITING"),
                new WorkflowStageResponse("kb",WorkflowStageStatus.RUNNING,"AI_MIGRATION_OWN_EDITING"))) {
            assertThat(SourceWorkflowGate.apply(new WorkflowResponse(null,List.of(candidate)),Map.of("state","EDITING"))
                    .stages().getFirst().status()).isEqualTo(WorkflowStageStatus.PENDING);
        }
        assertThat(SourceWorkflowGate.apply(workflow,Map.of("state","BASELINE_PENDING")).stages())
                .allMatch(s->s.status()==WorkflowStageStatus.PENDING && s.reasonCode().equals("SOURCE_BASELINE_PENDING"));
    }
}
