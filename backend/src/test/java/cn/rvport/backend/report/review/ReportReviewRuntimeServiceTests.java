package cn.rvport.backend.report.review;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.archive.ArchiveCandidateRegistrar;
import cn.rvport.backend.artifact.*;
import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.modelprofile.ModelExecutionSelection;
import cn.rvport.backend.report.*;
import cn.rvport.backend.task.*;
import cn.rvport.backend.worker.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.*;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;

class ReportReviewRuntimeServiceTests {
    @Test void bridgeFailureUsesExistingReportTaskAndLogContractWithoutPublication() throws Exception {
        var process=new cn.rvport.backend.codexprovider.CodexProcessResult(1,false,"PRIVATE","PRIVATE","PRIVATE",
                new cn.rvport.backend.codexprovider.ProcessExecutionDiagnostics(1000,20,2,22,true,1,"SUPERVISOR",false,null,null,
                        "BRIDGE_ADMISSION:REASONING_ENVELOPE_INVALID"));
        var failure=new ReportAiExecutionFailure(cn.rvport.backend.codexprovider.AgentExecutionFailure.describe(process,"CODEX",
                cn.rvport.backend.codexprovider.AgentCliIdentity.unknown(),"OPENCODEX"));
        when(ai.run(manifest,bound,ctx)).thenThrow(failure);
        assertThatThrownBy(()->service.generate(input,ctx)).isInstanceOfSatisfying(TaskExecutionException.class,error->{
            assertThat(error.errorCode()).isEqualTo("REPORT_AI_BRIDGE_REQUEST_INVALID");
            assertThat(new TaskRetryPolicy().shouldRetry(error.errorCode(),error)).isFalse();
        });
        var summary=ArgumentCaptor.forClass(Map.class);
        verify(reports).updateStatus(eq(report),eq(TaskStatus.FAILED),summary.capture());
        assertThat(summary.getValue()).containsEntry("errorCode","REPORT_AI_BRIDGE_REQUEST_INVALID");
        assertThat(failure.diagnostics()).containsEntry("reportId",report).containsEntry("attemptId",ctx.attemptId()).containsEntry("batchIndex",null);
        var review=ArgumentCaptor.forClass(Map.class);verify(reviews).finish(eq(report),eq("NOT_PUBLISHED"),review.capture());
        assertThat(review.getValue().get("diagnostics")).isEqualTo(summary.getValue().get("diagnostics"));
        var logged=ArgumentCaptor.forClass(String.class);verify(ctx).log(eq(TaskLogType.STDERR),logged.capture());
        assertThat(logged.getValue()).contains("REASONING_ENVELOPE_INVALID").doesNotContain("PRIVATE");
        verifyNoInteractions(publication,artifacts);
    }
    @Test void executionDiagnosticPersistsRealAttemptAndSameSafeSnapshotInBothSummaries() throws Exception {
        var facts=cn.rvport.backend.codexprovider.AgentExecutionFailure.describe(new cn.rvport.backend.codexprovider.CodexProcessResult(1,false,"PRIVATE prompt","PRIVATE key"),
                "DEEPSEEK_HARNESS",cn.rvport.backend.codexprovider.AgentCliIdentity.unknown(),"NATIVE_ADAPTER");
        var failure=new ReportAiExecutionFailure(facts).context(Map.of("batchIndex",3,"batchNumber",4,"validatedItems",96));
        when(ai.run(manifest,bound,ctx)).thenThrow(failure);
        assertThatThrownBy(()->service.generate(input,ctx)).isInstanceOfSatisfying(TaskExecutionException.class,
                e->assertThat(e.getCause()).isSameAs(failure));
        var summary=ArgumentCaptor.forClass(Map.class);
        verify(reports).updateStatus(eq(report),eq(TaskStatus.FAILED),summary.capture());
        Map<String,Object> diagnostics=(Map<String,Object>)summary.getValue().get("diagnostics");
        assertThat(diagnostics).containsEntry("attemptId",ctx.attemptId()).containsEntry("reportId",report).containsEntry("batchNumber",4);
        var review=ArgumentCaptor.forClass(Map.class);verify(reviews).finish(eq(report),eq("NOT_PUBLISHED"),review.capture());
        assertThat(review.getValue().get("diagnostics")).isEqualTo(diagnostics);
        var logged=ArgumentCaptor.forClass(String.class);verify(ctx).log(eq(TaskLogType.STDERR),logged.capture());
        assertThat(logged.getValue()).startsWith("REPORT_AI_EXECUTION_FAILURE {").doesNotContain("PRIVATE");
        verifyNoInteractions(publication,artifacts);
    }
    @Test void loggingAndFailurePersistenceCannotReplacePrimaryExecutionFailure() throws Exception {
        var failure=new ReportAiExecutionFailure(cn.rvport.backend.codexprovider.AgentExecutionFailure.describe(null,"DEEPSEEK_HARNESS",
                cn.rvport.backend.codexprovider.AgentCliIdentity.unknown(),"NATIVE_ADAPTER"));
        when(ai.run(manifest,bound,ctx)).thenThrow(failure);
        doThrow(new IllegalStateException("PRIVATE log")).when(ctx).log(any(),anyString());
        when(reports.updateStatus(eq(report),eq(TaskStatus.FAILED),anyMap())).thenThrow(new IllegalStateException("PRIVATE store"));
        assertThatThrownBy(()->service.generate(input,ctx)).isInstanceOfSatisfying(TaskExecutionException.class,e->{
            assertThat(e.getCause()).isSameAs(failure);assertThat(e.getMessage()).doesNotContain("PRIVATE");
        });
        assertThat(failure.diagnostics()).containsEntry("secondaryFailures",List.of("LOG_PERSISTENCE","REPORT_PERSISTENCE"));
    }
    final UUID report=UUID.randomUUID(), project=UUID.randomUUID(), source=UUID.randomUUID(), actor=UUID.randomUUID(), task=UUID.randomUUID();
    final ReportRepository reports=mock(ReportRepository.class);
    final ReviewWorkspaceRepository reviews=mock(ReviewWorkspaceRepository.class);
    final ReportAiReviewRuntime ai=mock(ReportAiReviewRuntime.class);
    final StoredArtifactService artifacts=mock(StoredArtifactService.class);
    final ReportReviewPublication publication=mock(ReportReviewPublication.class);
    final ArchiveCandidateRegistrar archives=mock(ArchiveCandidateRegistrar.class);
    final ReportReviewRuntimeService service=new ReportReviewRuntimeService(reports,reviews,ai,
            new ReportReviewRenderer(new ObjectMapper()),artifacts,publication,archives);
    final TaskExecutionContext ctx=mock(TaskExecutionContext.class,CALLS_REAL_METHODS);
    final ModelExecutionSelection bound=new ModelExecutionSelection(actor,UUID.randomUUID(),UUID.randomUUID());
    final ReportGenerateInput input=new ReportGenerateInput(project,source,report,actor,bound);
    final ReportView reportView=new ReportView(report,project,task,source,ReportType.EVALUATION,TaskStatus.QUEUED,"Report",Map.of(),null,actor,null,null);
    final ReportReviewManifest manifest=new ReportReviewManifest(project,source,"ctx",ReportMode.AI_ENHANCED,
            new ReportInputSelectionPolicy.Selection(project,source,"ctx",List.of()),new ReportSourceSnapshotService.Manifest(source,"digest",List.of(),null),List.of(),null,null);
    final ReportAiReviewRuntime.Reviewed reviewed=new ReportAiReviewRuntime.Reviewed(List.of(),Map.of("execution","NOT_REQUIRED"));
    @BeforeEach void setup() throws Exception {
        var taskView=new TaskView(task,project,"REPORT_GENERATE",TaskStatus.RUNNING,0,null,actor,null,null,null,null,60,null,null,0);
        when(ctx.task()).thenReturn(taskView);
        doReturn(UUID.randomUUID()).when(ctx).attemptId();
        when(reports.findById(report)).thenReturn(Optional.of(reportView));
        when(reviews.manifest(report)).thenReturn(manifest);
        when(reviews.matchesExecution(report,actor,bound)).thenReturn(true);
        when(ai.run(manifest,bound,ctx)).thenReturn(reviewed);
        when(artifacts.store(any(),eq(ctx))).thenReturn(new StoredArtifactView(UUID.randomUUID(),project,task,StoredArtifactOwnerType.MIGRATION_REPORT,report,"REPORT","bucket","object","text/html",20,"hash",Map.of(),null));
        when(publication.publish(eq(report),eq(manifest),eq(reviewed),anyMap(),eq("UNKNOWN"),any())).thenReturn(reportView);
    }
    @Test void verifiesWorkerIdentityBeforeAnyModelOrPublication() {
        for(var invalid:List.of(new ReportGenerateInput(project,source,report,UUID.randomUUID(),bound),
                new ReportGenerateInput(project,source,report,actor,new ModelExecutionSelection(actor,UUID.randomUUID(),bound.agentRuntimeId()))))
            assertThatThrownBy(()->service.generate(invalid,ctx)).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code()).isEqualTo("MODEL_EXECUTION_IDENTITY_MISSING"));
        assertThatThrownBy(()->service.generate(new ReportGenerateInput(project,UUID.randomUUID(),report,actor,bound),ctx)).hasMessage("REPORT_TASK_IDENTITY_MISMATCH");
        assertThatThrownBy(()->service.generate(null,ctx)).hasMessage("REPORT_TASK_INPUT_INVALID");
        verifyNoInteractions(ai,artifacts,publication,archives);
    }
    @Test void storesBothFormatsBeforePublishingAndArchiveFailureDoesNotRevokeReport() {
        doThrow(new IllegalStateException("archive")).when(archives).registerMigrationReport(any(),anyMap(),anyList());
        service.generate(input,ctx);
        var commands=ArgumentCaptor.forClass(StoredArtifactCreateCommand.class);
        verify(artifacts,times(2)).store(commands.capture(),eq(ctx));
        assertThat(commands.getAllValues()).extracting(StoredArtifactCreateCommand::artifactType).containsExactly("MIGRATION_REPORT_JSON","MIGRATION_REPORT_HTML");
        assertThat(commands.getAllValues()).allSatisfy(c->{assertThat(c.ownerId()).isEqualTo(report);assertThat(c.content()).isNotEmpty();});
        verify(publication).publish(eq(report),eq(manifest),eq(reviewed),anyMap(),eq("UNKNOWN"),any());
        verify(reviews,never()).finish(any(),any(),any());
    }
    @Test void invalidOutputDoesNotPublishOrLeakDiagnostics() throws Exception {
        when(ai.run(manifest,bound,ctx)).thenThrow(new IOException("untrusted sensitive detail"));
        assertThatThrownBy(()->service.generate(input,ctx)).hasMessage("REPORT_GENERATION_FAILED");
        verify(reviews).finish(report,"NOT_PUBLISHED",Map.of("execution","FAILED","errorCode","REPORT_GENERATION_FAILED"));
        verifyNoInteractions(artifacts,publication,archives);
    }
    @Test void resourceFailuresKeepTypedDiagnosticsAndTransientFailuresKeepRetryableCode() throws Exception {
        var failure=new ReportAiFailure("REPORT_AI_REVIEW_INPUT_TOO_LARGE","MATERIALIZE","SIZE",100,90,"bytes",true)
                .context(Map.of("totalItems",828,"validatedItems",0));
        when(ai.run(manifest,bound,ctx)).thenThrow(failure);
        assertThatThrownBy(()->service.generate(input,ctx)).isInstanceOfSatisfying(TaskExecutionException.class,
                error->{assertThat(error.errorCode()).isEqualTo("REPORT_AI_REVIEW_INPUT_TOO_LARGE");assertThat(new TaskRetryPolicy().shouldRetry(error.errorCode())).isFalse();});
        verify(reviews).finish(report,"NOT_PUBLISHED",Map.of("execution","FAILED","errorCode",failure.getMessage(),"diagnostics",failure.diagnostics()));
        for(String code:List.of("REPORT_AI_TIMEOUT","REPORT_AI_EXECUTION_FAILED")) {
            doThrow(new IOException(code)).when(ai).run(manifest,bound,ctx);
            assertThatThrownBy(()->service.generate(input,ctx)).isInstanceOfSatisfying(TaskExecutionException.class,
                    error->{assertThat(error.errorCode()).isEqualTo(code);assertThat(new TaskRetryPolicy().shouldRetry(error.errorCode())).isTrue();});
        }
        verifyNoInteractions(artifacts,publication,archives);
    }
    @Test void leaseLossDoesNotLetOldWorkerMarkReportFailed() throws Exception {
        when(ai.run(manifest,bound,ctx)).thenThrow(new TaskAttemptLostException());
        assertThatThrownBy(()->service.generate(input,ctx)).isInstanceOf(TaskAttemptLostException.class);
        verify(reviews,never()).finish(any(),any(),any()); verifyNoInteractions(publication,archives);
    }
    @Test void sandboxLossAfterEnqueuePreservesPublicTaskFailureCode() throws Exception {
        when(ai.run(manifest,bound,ctx)).thenThrow(new IOException("REPORT_AI_SANDBOX_UNAVAILABLE"));
        assertThatThrownBy(()->service.generate(input,ctx)).isInstanceOfSatisfying(TaskExecutionException.class,error->{
            assertThat(error.errorCode()).isEqualTo("REPORT_AI_SANDBOX_UNAVAILABLE");
            assertThat(error.safeMessage()).contains("沙箱不可用","sandbox is unavailable");
        });
        verify(reviews).finish(report,"NOT_PUBLISHED",Map.of("execution","FAILED","errorCode","REPORT_AI_SANDBOX_UNAVAILABLE"));
        verifyNoInteractions(publication,artifacts,archives);
    }
    @Test void redeliveryOfAPublishedDraftPreservesManualAdjustments() {
        var published = new ReportView(report,project,task,source,ReportType.EVALUATION,TaskStatus.SUCCEEDED,
                "报告",Map.of(),null,actor,null,null);
        when(reports.findById(report)).thenReturn(Optional.of(published));
        when(reviews.draft(report)).thenReturn(Optional.of(new ReviewWorkspaceRepository.Draft(
                report,project,source,"ctx","CURRENT",1,1,true,null,null)));
        service.generate(input,ctx);
        verifyNoInteractions(ai,publication,artifacts,archives);
        verify(reports,never()).updateStatus(any(),any(),any());
    }
    @Test void wrongProjectReportOrFrozenRevisionCannotPublishDispositions() {
        var other = UUID.randomUUID();
        for (var invalid : List.of(new ReportGenerateInput(project,source,null,actor,bound),new ReportGenerateInput(other,source,report,actor,bound)))
            assertThatThrownBy(()->service.generate(invalid,ctx)).hasMessage("REPORT_TASK_INPUT_INVALID");
        for (var mismatch : List.of("task","project","actor","manifestProject","manifestSource")) {
            var stored = new ReportView(report,mismatch.equals("project")?other:project,mismatch.equals("task")?other:task,
                    source,ReportType.EVALUATION,TaskStatus.QUEUED,"报告",Map.of(),null,mismatch.equals("actor")?other:actor,null,null);
            var frozen = new ReportReviewManifest(mismatch.equals("manifestProject")?other:project,mismatch.equals("manifestSource")?other:source,
                    "ctx",manifest.mode(),manifest.selection(),manifest.source(),List.of(),null,null);
            when(reports.findById(report)).thenReturn(Optional.of(stored));
            when(reviews.manifest(report)).thenReturn(frozen);
            assertThatThrownBy(()->service.generate(input,ctx)).hasMessage("REPORT_TASK_IDENTITY_MISMATCH");
        }
        verifyNoInteractions(ai,publication,artifacts);
    }
    @Test void cancelledOrInterruptedAiRunCannotInitializeADraft() throws Exception {
        doThrow(new TaskCancelledException("cancelled")).doThrow(new InterruptedException()).when(ai).run(manifest,bound,ctx);
        assertThatThrownBy(()->service.generate(input,ctx)).isInstanceOf(TaskCancelledException.class);
        verify(reports,never()).updateStatus(eq(report),eq(TaskStatus.CANCELLED),anyMap());
        verify(reviews,never()).finish(any(),any(),any());
        try {
            assertThatThrownBy(()->service.generate(input,ctx)).isInstanceOf(TaskCancelledException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally { Thread.interrupted(); }
        verifyNoInteractions(publication,artifacts,archives);
    }
    @Test void missingRequiredArtifactStopsPublication() {
        when(artifacts.store(any(),eq(ctx))).thenThrow(new IllegalStateException("REPORT_ARTIFACT_MISSING"));
        assertThatThrownBy(()->service.generate(input,ctx)).hasMessage("REPORT_ARTIFACT_MISSING");
        verify(reviews).finish(report,"NOT_PUBLISHED",Map.of("execution","FAILED","errorCode","REPORT_ARTIFACT_MISSING"));
        verifyNoInteractions(publication,archives);
    }
}
