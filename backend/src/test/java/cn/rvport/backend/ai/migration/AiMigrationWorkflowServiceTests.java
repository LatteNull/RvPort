package cn.rvport.backend.ai.migration;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.source.baseline.*;
import cn.rvport.backend.project.ProjectOverviewResponse.WorkflowStageStatus;
import cn.rvport.backend.task.TaskStatus;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class AiMigrationWorkflowServiceTests {
    final UUID project=UUID.randomUUID(),source=UUID.randomUUID();
    final SourceWorkspaceRepository workspaces=mock(SourceWorkspaceRepository.class);
    final AiMigrationReportSource reports=mock(AiMigrationReportSource.class);
    final AiMigrationWorkflowRepository runs=mock(AiMigrationWorkflowRepository.class);
    final cn.rvport.backend.modelprofile.ModelProfileService models=mock(cn.rvport.backend.modelprofile.ModelProfileService.class);
    final AiMigrationWorkflowService service=new AiMigrationWorkflowService(workspaces,reports,runs,models);
    final AiMigrationReportSource.CurrentReport report=new AiMigrationReportSource.CurrentReport(UUID.randomUUID(),"context",5,2,3);
    SourceWorkspace workspace(SourceWorkspace.State state) {
        return new SourceWorkspace(project,"GIT","a".repeat(40),"a".repeat(40),state==SourceWorkspace.State.BASELINE_PENDING?"b".repeat(40):"a".repeat(40),
                source,source,state,2,1,1,"/private/repo");
    }
    void ready() { when(workspaces.find(project)).thenReturn(Optional.of(workspace(SourceWorkspace.State.READY)));when(reports.eligible(project)).thenReturn(Optional.of(report)); }
    @Test void sourceGateAndOwnEditingValidateCurrentReportWithoutMutatingHistory() {
        assertThat(service.current(project,source).reasonCode()).isEqualTo("SOURCE_WORKSPACE_UNINITIALIZED");
        for(var state:List.of(SourceWorkspace.State.EDITING,SourceWorkspace.State.BASELINE_PENDING,SourceWorkspace.State.RECOVERY_REQUIRED)) {
            when(workspaces.find(project)).thenReturn(Optional.of(workspace(state)));
            var stage=service.current(project,source);
            assertThat(stage.status()).isEqualTo(WorkflowStageStatus.PENDING);assertThat(stage.canStart()).isFalse();
            assertThat(stage.message()).isNotBlank();assertThat(stage.messageEn()).isNotBlank();
        }
        when(workspaces.find(project)).thenReturn(Optional.of(workspace(SourceWorkspace.State.EDITING)));
        when(reports.eligible(project)).thenReturn(Optional.of(report));
        when(runs.ownEditing(project,report)).thenReturn(true);
        var current=service.current(project,source);
        assertThat(current.status()).isEqualTo(WorkflowStageStatus.RUNNING);
        assertThat(current.reasonCode()).isEqualTo("AI_MIGRATION_OWN_EDITING");assertThat(current.canStart()).isFalse();
        when(reports.eligible(project)).thenThrow(new ApiException(HttpStatus.CONFLICT,"AI_MIGRATION_REPORT_STALE","stale"));
        assertThat(service.current(project,source).status()).isEqualTo(WorkflowStageStatus.PENDING);
        var unexpected=new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,"DB_ERROR","db");
        doThrow(unexpected).when(reports).eligible(project);
        assertThatThrownBy(()->service.current(project,source)).isSameAs(unexpected);
    }
    @Test void currentInputControlsExecutionAndMissingIdentityNeverMeansDone() {
        ready();
        assertThat(service.current(project,source).reasonCode()).isEqualTo("AI_MIGRATION_MISSING");
        for(boolean known:List.of(false,true)) {
            when(runs.latestIdentityKnown(project)).thenReturn(Optional.of(known));
            var response=service.current(project,source);
            assertThat(response.reasonCode()).isEqualTo(known?"AI_MIGRATION_CONTEXT_CHANGED":"AI_MIGRATION_INPUT_IDENTITY_UNAVAILABLE");
            assertThat(response.status()).isEqualTo(WorkflowStageStatus.PENDING);assertThat(response.canStart()).isTrue();
        }
        for(var status:TaskStatus.values()) {
            when(runs.current(project,report)).thenReturn(Optional.of(status.name()));
            var actual=service.current(project,source);
            var expected=switch(status) {
                case PENDING,QUEUED,RUNNING -> WorkflowStageStatus.RUNNING;
                case SUCCEEDED -> WorkflowStageStatus.DONE;
                default -> WorkflowStageStatus.BLOCKED;
            };
            assertThat(actual.status()).isEqualTo(expected);
            assertThat(actual.canStart()).isEqualTo(expected!=WorkflowStageStatus.RUNNING);
            assertThat(actual.message()).isNotBlank();assertThat(actual.messageEn()).isNotBlank();
        }
    }
    @Test void ownEditingIsVisibleToOtherAuthorizedReadersWithoutTheirModelOrSession() {
        when(workspaces.find(project)).thenReturn(Optional.of(workspace(SourceWorkspace.State.EDITING)));
        when(reports.eligible(project)).thenReturn(Optional.of(report));when(runs.ownEditing(project,report)).thenReturn(true);
        var owner=service.current(project,source);
        assertThat(service.current(project,UUID.randomUUID())).isEqualTo(owner);
        assertThat(service.current(project,null)).isEqualTo(owner);
        assertThat(owner.status()).isEqualTo(WorkflowStageStatus.RUNNING);
        assertThat(owner.canStart()).isFalse();verifyNoInteractions(models);
        when(runs.ownEditing(project,report)).thenReturn(false);
        var releasedOrStale=service.current(project,source);
        assertThat(releasedOrStale.status()).isEqualTo(WorkflowStageStatus.PENDING);
        assertThat(releasedOrStale.reasonCode()).isEqualTo("SOURCE_WORKSPACE_EDITING");
        assertThat(releasedOrStale.messageEn()).doesNotContain("migration is running");
    }
    @Test void canStartUsesReadersPersonalBindingWithoutReplacingHistoricalExecution() {
        ready();when(runs.current(project,report)).thenReturn(Optional.of("SUCCEEDED"));
        assertThat(service.current(project,null).canStart()).isFalse();
        for(String code:List.of("MODEL_ASSIGNMENT_MISSING","MODEL_ASSIGNMENT_PROFILE_DISABLED","MODEL_ASSIGNMENT_AGENT_DISABLED","MODEL_CONFIGURATION_USER_UNAVAILABLE")) {
            doThrow(new ApiException(HttpStatus.BAD_REQUEST,code,"configuration")).when(models)
                    .resolveAgentForStage(cn.rvport.backend.modelprofile.ModelProfileStage.AI_MIGRATION,source);
            var stage=service.current(project,source);
            assertThat(stage.status()).isEqualTo(WorkflowStageStatus.DONE);
            assertThat(stage.canStart()).isFalse();
        }
        UUID other=UUID.randomUUID();
        assertThat(service.current(project,other).canStart()).isTrue();
        var failure=new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,"MODEL_PROFILE_SECRET_DECRYPT_FAILED","failed");
        doThrow(failure).when(models).resolveAgentForStage(cn.rvport.backend.modelprofile.ModelProfileStage.AI_MIGRATION,other);
        assertThatThrownBy(()->service.current(project,other)).isSameAs(failure);
        verify(models,never()).resolveAgentForStage(any(),isNull());
    }
    @Test void absentStaleAndEmptyReportsCannotStartWhileUnexpectedErrorsPropagate() {
        ready();when(reports.eligible(project)).thenReturn(Optional.empty());
        assertThat(service.current(project,source).reasonCode()).isEqualTo("AI_MIGRATION_REPORT_REQUIRED");
        var empty=new AiMigrationReportSource.CurrentReport(report.reportId(),"context",0);
        when(reports.eligible(project)).thenReturn(Optional.of(empty));
        assertThat(service.current(project,source).canStart()).isFalse();
        when(reports.eligible(project)).thenThrow(new ApiException(HttpStatus.CONFLICT,"AI_MIGRATION_REPORT_STALE","stale"));
        when(runs.latestIdentityKnown(project)).thenReturn(Optional.of(true));
        assertThat(service.current(project,source).reasonCode()).isEqualTo("AI_MIGRATION_CONTEXT_CHANGED");
        assertThat(service.current(project,source).canStart()).isFalse();
        var unexpected=new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,"DB_ERROR","db");
        doThrow(unexpected).when(reports).eligible(project);
        assertThatThrownBy(()->service.current(project,source)).isSameAs(unexpected);
    }
}
