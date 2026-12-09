package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import cn.rvport.backend.project.ProjectOverviewResponse.*;
import cn.rvport.backend.report.review.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class SourceWorkflowGateTests {
    @Test void editingWithoutPublishedCommitKeepsBaselineResultsAndMigrationFocus() {
        var list=new CurrentFixListResolver.Current(true,UUID.randomUUID(),UUID.randomUUID(),3L,8,"CONFIRMED_WITH_ITEMS");
        var review=new ReportWorkflowSummary(ReportWorkflowSummary.State.CONFIRMED_WITH_ITEMS,list.reportId(),null,"CONFIRMED_WITH_ITEMS",0L,8L);
        var stages=new ArrayList<>(List.of("project","assets","kb","rv-dependency-analysis","memory-order-analysis",
                "floating-point-analysis","report","manual","build","test").stream()
                .map(id->new WorkflowStageResponse(id,WorkflowStageStatus.DONE,"READY","PARTIAL",false,"完成","Complete",false,true)).toList());
        var migration=new WorkflowStageResponse("ai-migration",WorkflowStageStatus.RUNNING,"AI_MIGRATION_OWN_EDITING",null,null,"迁移中","Running",false,false);
        stages.add(migration);
        var original=new WorkflowResponse("report",stages,list,review);
        var actual=SourceWorkflowGate.apply(original,Map.of("state","EDITING","headCommit","a".repeat(40),"baselineCommit","a".repeat(40)));
        assertThat(actual.recommendedStageId()).isEqualTo("ai-migration");
        assertThat(actual.currentFixList()).isSameAs(list);
        assertThat(actual.reportReview()).isSameAs(review);
        assertThat(actual.stages().getLast()).isEqualTo(migration);
        for(var stage:actual.stages().subList(0,stages.size()-1)) {
            assertThat(stage.status()).isEqualTo(WorkflowStageStatus.DONE);
            assertThat(stage.analysisStatus()).isEqualTo("PARTIAL");
            assertThat(stage.analysisComplete()).isFalse();
            assertThat(stage.canStart()).isEqualTo(Set.of("project","build","test").contains(stage.id()));
        }
        assertThat(original.stages().get(2).canStart()).isTrue();
    }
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
        var editing=SourceWorkflowGate.apply(new WorkflowResponse("report",List.of(
                new WorkflowStageResponse("assets",WorkflowStageStatus.DONE,"ACTIVE_SOURCE_READY"),own)),
                Map.of("state","EDITING","headCommit","a".repeat(40),"baselineCommit","a".repeat(40)));
        assertThat(editing.stages().getFirst().status()).isEqualTo(WorkflowStageStatus.DONE);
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

    @Test void editingDoesNotReviveInvalidResultsOrInventAnActiveMigration() {
        var pending=new WorkflowStageResponse("kb",WorkflowStageStatus.PENDING,"KB_SCAN_STALE",null,null,"旧结果","Old result",false,true);
        var list=new CurrentFixListResolver.Current(false,UUID.randomUUID(),null,1L,0,"REPORT_CONTEXT_CHANGED");
        for(var status:WorkflowStageStatus.values()) {
            var migration=new WorkflowStageResponse("ai-migration",status,"AI_MIGRATION_RUNNING");
            var result=SourceWorkflowGate.apply(new WorkflowResponse("assets",List.of(pending,migration,
                    new WorkflowStageResponse("manual",WorkflowStageStatus.PENDING,"REPORT_REQUIRED")),list,null),
                    Map.of("state","EDITING","headCommit","a","baselineCommit","a"));
            assertThat(result.recommendedStageId()).isEqualTo("manual");
            assertThat(result.currentFixList()).isSameAs(list);
            assertThat(result.reportReview()).isNull();
            assertThat(result.stages()).allSatisfy(stage->{
                assertThat(stage.status()).isEqualTo(WorkflowStageStatus.PENDING);
                assertThat(stage.canStart()).isFalse();
                assertThat(stage.reasonCode()).isEqualTo("SOURCE_WORKSPACE_EDITING");
                assertThat(stage.message()).isNotBlank();assertThat(stage.messageEn()).isNotBlank();
            });
            assertThat(result.stages().getLast().messageEn()).contains("release");
        }
    }

    @Test void publishedCandidateOrUntrustedEditingIdentityCannotPreserveCurrentResults() {
        var workflow=new WorkflowResponse("ai-migration",List.of(new WorkflowStageResponse("assets",WorkflowStageStatus.DONE,"READY"),
                new WorkflowStageResponse("ai-migration",WorkflowStageStatus.RUNNING,"AI_MIGRATION_OWN_EDITING")));
        for(var facts:List.of(Map.<String,Object>of("state","EDITING","headCommit","b","baselineCommit","a"),
                Map.<String,Object>of("state","EDITING","headCommit","","baselineCommit",""),
                Map.<String,Object>of("state","EDITING","headCommit",123,"baselineCommit",123),
                Map.<String,Object>of("state","EDITING","headCommit","a"),Map.<String,Object>of("state","EDITING"))) {
            var result=SourceWorkflowGate.apply(workflow,facts);
            assertThat(result.recommendedStageId()).isEqualTo("assets");
            assertThat(result.stages()).allMatch(stage->stage.status()==WorkflowStageStatus.PENDING);
        }
    }
}
