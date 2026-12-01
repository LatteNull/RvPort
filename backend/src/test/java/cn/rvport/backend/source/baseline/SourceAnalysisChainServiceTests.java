package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static cn.rvport.backend.source.baseline.SourceWorkspaceTests.*;
import static cn.rvport.backend.source.baseline.SourceAnalysisChainRepository.State.*;
import cn.rvport.backend.kb.*;
import cn.rvport.backend.project.ProjectAccessService;
import cn.rvport.backend.report.review.*;
import cn.rvport.backend.task.*;
import cn.rvport.backend.user.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

class SourceAnalysisChainServiceTests {
    final UUID id=UUID.randomUUID(),actor=UUID.randomUUID(),task=UUID.randomUUID(),run=UUID.randomUUID();
    final SourceAnalysisChainRepository chains=mock(SourceAnalysisChainRepository.class);
    final SourceBaselineConfirmationRepository confirmations=mock(SourceBaselineConfirmationRepository.class);
    final SourceWorkspaceRepository workspaces=mock(SourceWorkspaceRepository.class);
    final SourceBaselineEligibility eligibility=mock(SourceBaselineEligibility.class);
    final SourceOperationRepository receipts=mock(SourceOperationRepository.class);
    final KbScanService kb=mock(KbScanService.class);
    final KbScanRepository kbRuns=mock(KbScanRepository.class);
    final TaskRepository tasks=mock(TaskRepository.class);
    final ReportReviewGenerationService reports=mock(ReportReviewGenerationService.class);
    final ReportInputSelectionPolicy inputs=mock(ReportInputSelectionPolicy.class);
    final ReviewWorkspaceRepository reviews=mock(ReviewWorkspaceRepository.class);
    final ProjectAccessService access=mock(ProjectAccessService.class);
    final UserRepository users=mock(UserRepository.class);
    final ObjectMapper mapper=new ObjectMapper().findAndRegisterModules();
    final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);
    final SourceAnalysisChainService service=new SourceAnalysisChainService(chains,confirmations,workspaces,eligibility,receipts,kb,kbRuns,tasks,reports,inputs,reviews,access,users,mapper,tx);
    @BeforeEach void setup() {
        when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus());when(receipts.replay(any(),any(),any(),any(),any())).thenReturn(null);
        when(users.findById(actor)).thenReturn(Optional.of(new UserView(actor,"u","U",null,false,false,UserStatus.ACTIVE,null,null,null)));
        when(confirmations.reportGuard(PROJECT)).thenReturn(Map.of("generationSequence",1L));
    }
    @Test void failedCancelledAndSuccessfulKbHaveExplicitTransitionsWithoutBorrowingResults() {
        for(var status:List.of(TaskStatus.PENDING,TaskStatus.QUEUED,TaskStatus.RUNNING,TaskStatus.FAILED,TaskStatus.CANCELLED,TaskStatus.TIMEOUT,TaskStatus.SUCCEEDED)) {
            reset(chains);var chain=chain(KB_RUNNING);when(chains.find(PROJECT,id)).thenReturn(Optional.of(chain));
            when(chains.steps(id)).thenReturn(List.of(new SourceAnalysisChainRepository.Step("KB",task,run,1,"QUEUED")));
            when(tasks.findById(task)).thenReturn(Optional.of(new TaskView(task,PROJECT,"KB_SCAN",status,0,null,actor,null,null,null,null,null,null,null,0)));
            when(kbRuns.findById(run)).thenReturn(Optional.of(new KbScanView(run,PROJECT,task,BASE,"v1",Map.of(),TaskStatus.SUCCEEDED,Map.of(),null,null)));
            service.advance(PROJECT,id);
            if(status==TaskStatus.SUCCEEDED)verify(chains).transition(chain,PENDING_REPORT,null);
            else if(status==TaskStatus.FAILED || status==TaskStatus.CANCELLED || status==TaskStatus.TIMEOUT)verify(chains).transition(chain,FAILED,"SOURCE_CHAIN_KB_FAILED");
            else verify(chains,never()).transition(any(),any(),any());
        }
        verifyNoInteractions(reports);
    }
    @Test void editingBlocksAndNewHeadSupersedesWithoutCreatingTasks() {
        for(String reason:List.of("SOURCE_WORKSPACE_EDITING","SOURCE_BASELINE_PENDING","SOURCE_INPUT_SUPERSEDED")) {
            reset(chains);var chain=chain(PENDING_KB);when(chains.find(PROJECT,id)).thenReturn(Optional.of(chain));
            doThrow(SourceWorkspace.conflict(reason)).when(eligibility).requireUnchanged(any());service.advance(PROJECT,id);
            verify(chains).transition(chain,"SOURCE_WORKSPACE_EDITING".equals(reason)?BLOCKED:SUPERSEDED,reason);
        }
        verifyNoInteractions(kb,reports);
    }
    @Test void changedHumanReportOrUnavailableActorCannotAdvanceTheChain() {
        var chain=chain(PENDING_REPORT);when(chains.find(PROJECT,id)).thenReturn(Optional.of(chain));
        when(confirmations.reportGuard(PROJECT)).thenReturn(Map.of("generationSequence",2L));service.advance(PROJECT,id);
        verify(chains).transition(chain,SUPERSEDED,"SOURCE_CHAIN_SUPERSEDED");
        when(users.findById(actor)).thenReturn(Optional.empty());service.advance(PROJECT,id);
        verify(chains).transition(chain,BLOCKED,"SOURCE_CHAIN_ACTOR_UNAVAILABLE");verifyNoInteractions(reports,inputs);
    }
    @Test void resumeUsesOnlyOriginalActorAndSameVersionWithReceiptReplay() {
        var chain=chain(FAILED);when(chains.find(PROJECT,id)).thenReturn(Optional.of(chain));
        when(chains.steps(id)).thenReturn(List.of(new SourceAnalysisChainRepository.Step("KB",task,run,1,"FAILED")));
        assertThatThrownBy(()->service.resume(PROJECT,id,UUID.randomUUID(),true,1,"key")).hasMessageContaining("原确认者");
        assertThatThrownBy(()->service.resume(PROJECT,id,actor,false,2,"key")).isInstanceOf(cn.rvport.backend.common.error.ApiException.class);
        assertThat(service.resume(PROJECT,id,actor,false,1,"key")).containsEntry("actorId",actor);verify(chains).transition(chain,PENDING_KB,null);
        when(receipts.replay(PROJECT,actor,"CHAIN_RESUME","again",id+":1")).thenReturn(Map.of("replayed",true));
        assertThat(service.resume(PROJECT,id,actor,false,1,"again")).containsEntry("replayed",true);verify(chains,times(1)).transition(any(),any(),any());
    }
    @Test void terminalChainsDoNotRunAndGuardComparesPersistedNumericAndUuidRepresentations() {
        for(var state:List.of(SUCCEEDED,FAILED,BLOCKED,SUPERSEDED)) {when(chains.find(PROJECT,id)).thenReturn(Optional.of(chain(state)));service.advance(PROJECT,id);}
        verifyNoInteractions(users,kb,reports);
        assertThat(SourceAnalysisChainService.sameGuard(Map.of("n",1L,"id",id),Map.of("n",1,"id",id.toString()))).isTrue();
        assertThat(SourceAnalysisChainService.sameGuard(Map.of("n",1),Map.of("n",2))).isFalse();
        assertThat(SourceAnalysisChainService.sameGuard(Map.of("n",1),Map.of())).isFalse();
    }
    @Test void pendingKbUsesFrozenOptionsAndRegistersExactlyOneLogicalStep() {
        var identity=cn.rvport.backend.analysis.AnalysisInputPlan.Identity.of("c,cpp","x86","riscv64",Map.of(),List.of(".git","build"),"v1");
        var options=new KbScanService.ResolvedOptions(identity,"v1",identity.scanScope(),identity.excludePaths());
        var original=chain(PENDING_KB);var input=new LinkedHashMap<>(original.input());input.put("scanOptions",options);
        var pending=new SourceAnalysisChainRepository.Chain(id,PROJECT,original.confirmationId(),actor,1,PENDING_KB,input,original.reportGuard(),null);
        when(chains.find(PROJECT,id)).thenReturn(Optional.of(pending));when(kb.resolveOptions(any())).thenReturn(options);
        when(kb.create(eq(PROJECT),any(),eq(actor),eq(false),isNull())).thenReturn(new TaskResponse(task,PROJECT,"KB_SCAN",TaskStatus.PENDING,0,null,null,null,null,null,null,null,Map.of()));
        when(kbRuns.findByTaskId(task)).thenReturn(Optional.of(new KbScanView(run,PROJECT,task,BASE,"v1",Map.of(),TaskStatus.PENDING,Map.of(),null,null)));
        service.advance(PROJECT,id);verify(chains).queued(pending,"KB",task,run,pending.reportGuard());
        verify(kb).create(eq(PROJECT),argThat(request->request.sourceRevisionId().equals(BASE) && request.excludePaths().equals(identity.excludePaths())
                && request.sourceArch().equals("x86")),eq(actor),eq(false),isNull());
        when(kb.resolveOptions(any())).thenReturn(null);service.advance(PROJECT,id);
        verify(chains).transition(pending,BLOCKED,"SOURCE_CHAIN_CONFIGURATION_CHANGED");
        verify(kb,times(1)).create(any(),any(),any(),anyBoolean(),any());
    }
    @Test void reportCallbackPinsOwnKbFrozenActorAndModelAndRejectsSupersededChain() {
        var original=chain(PENDING_REPORT);var input=new LinkedHashMap<>(original.input());
        var model=new cn.rvport.backend.modelprofile.ModelExecutionSelection(actor,UUID.randomUUID(),UUID.randomUUID());
        input.put("afterConfirm","KB_AI_ENHANCED");input.put("modelExecution",model);
        var pending=new SourceAnalysisChainRepository.Chain(id,PROJECT,original.confirmationId(),actor,1,PENDING_REPORT,input,original.reportGuard(),null);
        when(chains.find(PROJECT,id)).thenReturn(Optional.of(pending));
        when(chains.steps(id)).thenReturn(List.of(new SourceAnalysisChainRepository.Step("KB",task,run,1,"SUCCEEDED")));
        var selected=new ReportInputSelectionPolicy.Selection(PROJECT,BASE,"context",List.of(new ReportInputSelectionPolicy.Source(
                "KB_FINDING",run,"SUCCEEDED",null,null,Map.of(),List.of(),List.of())));
        when(inputs.current(PROJECT)).thenReturn(selected);
        var callback=org.mockito.ArgumentCaptor.forClass(ReportReviewGenerationService.AutomaticGeneration.class);
        service.advance(PROJECT,id);
        verify(reports).create(eq(PROJECT),argThat(request->request.mode()==ReportMode.AI_ENHANCED && request.baseReportId()==null),
                eq("source-chain:"+id+":1"),eq(actor),eq(false),callback.capture());
        assertThat(callback.getValue().modelSelection()).isEqualTo(model);
        callback.getValue().validate(selected,model);UUID report=UUID.randomUUID();callback.getValue().registered(task,report);
        verify(chains).queued(pending,"REPORT",task,report,pending.reportGuard());
        assertThatThrownBy(()->callback.getValue().validate(selected,null)).hasMessageContaining("配置");
        when(chains.find(PROJECT,id)).thenReturn(Optional.of(chain(SUPERSEDED)));
        assertThatThrownBy(()->callback.getValue().validate(selected,model)).isInstanceOf(cn.rvport.backend.common.error.ApiException.class);
        when(chains.find(PROJECT,id)).thenReturn(Optional.of(pending));
        when(inputs.current(PROJECT)).thenReturn(new ReportInputSelectionPolicy.Selection(PROJECT,BASE,"ctx",List.of()));
        service.advance(PROJECT,id);verify(chains).transition(pending,BLOCKED,"SOURCE_CHAIN_RESULT_UNAVAILABLE");
    }
    @Test void schedulerContinuesAfterOneBrokenChainAndSkipsEmptyQueue() {
        var scheduler=new SourceAnalysisChainScheduler(chains,mock(SourceAnalysisChainService.class));scheduler.advance();
        var advancing=mock(SourceAnalysisChainService.class);scheduler=new SourceAnalysisChainScheduler(chains,advancing);
        var first=chain(PENDING_KB);UUID second=UUID.randomUUID();
        var other=new SourceAnalysisChainRepository.Chain(second,PROJECT,UUID.randomUUID(),actor,1,PENDING_KB,first.input(),first.reportGuard(),null);
        when(chains.pending()).thenReturn(List.of(first,other));doThrow(new IllegalStateException("private path")).when(advancing).advance(PROJECT,id);
        scheduler.advance();verify(advancing).advance(PROJECT,second);
    }
    private SourceAnalysisChainRepository.Chain chain(SourceAnalysisChainRepository.State state) {
        return new SourceAnalysisChainRepository.Chain(id,PROJECT,UUID.randomUUID(),actor,1,state,Map.of("sourceBaseline",SourceBaselineEligibility.identity(workspace(SourceWorkspace.State.READY,false)),
                "afterConfirm","KB_STANDARD"),Map.of("generationSequence",1L),null);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"valid","historical","foreign-source","missing"})
    void reportStepSucceedsOnlyForItsOwnCurrentPublishedReport(String fault) {
        var chain=chain(REPORT_RUNNING);when(chains.find(PROJECT,id)).thenReturn(Optional.of(chain));
        when(chains.steps(id)).thenReturn(List.of(new SourceAnalysisChainRepository.Step("REPORT",task,run,1,"QUEUED")));
        when(tasks.findById(task)).thenReturn(Optional.of(new TaskView(task,PROJECT,"REPORT_GENERATE",TaskStatus.SUCCEEDED,100,null,actor,null,null,null,null,null,null,null,0)));
        var draft=new ReviewWorkspaceRepository.Draft(run,PROJECT,fault.equals("foreign-source")?HEAD:BASE,"ctx",fault.equals("historical")?"HISTORICAL_SUPERSEDED":"CURRENT",1,1,true,null,null);
        when(reviews.draft(run)).thenReturn(fault.equals("missing")?Optional.empty():Optional.of(draft));service.advance(PROJECT,id);
        if(fault.equals("valid")){verify(chains).finishStep(id,"REPORT","SUCCEEDED");verify(chains).transition(chain,SUCCEEDED,null);}
        else verify(chains).transition(eq(chain),eq(fault.equals("missing")?BLOCKED:SUPERSEDED),any());
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"no-step","no-task","no-run","failed-run","wrong-source"})
    void completedTaskWithoutMatchingKbResultCannotAdvance(String fault) {
        var chain=chain(KB_RUNNING);when(chains.find(PROJECT,id)).thenReturn(Optional.of(chain));
        when(chains.steps(id)).thenReturn(fault.equals("no-step")?List.of():List.of(new SourceAnalysisChainRepository.Step("KB",task,run,1,"QUEUED")));
        when(tasks.findById(task)).thenReturn(fault.equals("no-task")?Optional.empty():Optional.of(new TaskView(task,PROJECT,"KB_SCAN",TaskStatus.SUCCEEDED,100,null,actor,null,null,null,null,null,null,null,0)));
        when(kbRuns.findById(run)).thenReturn(fault.equals("no-run")?Optional.empty():Optional.of(new KbScanView(run,PROJECT,task,fault.equals("wrong-source")?HEAD:BASE,"v1",Map.of(),
                fault.equals("failed-run")?TaskStatus.FAILED:TaskStatus.SUCCEEDED,Map.of(),null,null)));
        service.advance(PROJECT,id);verify(chains).transition(chain,BLOCKED,"SOURCE_CHAIN_RESULT_UNAVAILABLE");verifyNoInteractions(reports);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"PENDING,,PENDING_KB","QUEUED,,KB_RUNNING","SUCCEEDED,,PENDING_REPORT","SUCCEEDED,FAILED,PENDING_REPORT","SUCCEEDED,CANCELLED,PENDING_REPORT","SUCCEEDED,QUEUED,REPORT_RUNNING"})
    void resumeChoosesTheExistingStepWithoutDuplicatingRunningTasks(String kbState,String reportState,String next) {
        var chain=chain(BLOCKED);when(chains.find(PROJECT,id)).thenReturn(Optional.of(chain));
        var steps=new ArrayList<SourceAnalysisChainRepository.Step>();steps.add(new SourceAnalysisChainRepository.Step("KB",kbState.equals("PENDING")?null:task,run,1,kbState));
        if(reportState!=null)steps.add(new SourceAnalysisChainRepository.Step("REPORT",UUID.randomUUID(),UUID.randomUUID(),1,reportState));
        when(chains.steps(id)).thenReturn(steps);
        assertThat(service.resume(PROJECT,id,actor,false,1,"resume")).containsEntry("actorId",actor);
        verify(chains).transition(chain,SourceAnalysisChainRepository.State.valueOf(next),null);verifyNoInteractions(kb,reports);
    }
    @Test void disabledOrPasswordPendingActorAndMalformedIdentityBlockDispatch() {
        var chain=chain(KB_RUNNING);when(chains.find(PROJECT,id)).thenReturn(Optional.of(chain));
        for(var user:List.of(new UserView(actor,"u","U",null,false,false,UserStatus.DISABLED,null,null,null),new UserView(actor,"u","U",null,false,true,UserStatus.ACTIVE,null,null,null))) {
            when(users.findById(actor)).thenReturn(Optional.of(user));service.advance(PROJECT,id);
        }
        verify(chains,times(2)).transition(chain,BLOCKED,"SOURCE_CHAIN_ACTOR_UNAVAILABLE");
        when(users.findById(actor)).thenReturn(Optional.of(new UserView(actor,"u","U",null,false,false,UserStatus.ACTIVE,null,null,null)));
        for(Object identity:List.of("malformed",Map.of(),new SourceBaselineEligibility.Identity(UUID.randomUUID(),BASE,A,A,1))) {
            var invalid=new SourceAnalysisChainRepository.Chain(id,PROJECT,chain.confirmationId(),actor,1,KB_RUNNING,Map.of("sourceBaseline",identity),chain.reportGuard(),null);
            when(chains.find(PROJECT,id)).thenReturn(Optional.of(invalid));service.advance(PROJECT,id);verify(chains).transition(invalid,SUPERSEDED,"SOURCE_INPUT_SUPERSEDED");
        }
        verifyNoInteractions(kb,reports);
    }
    @Test void publishedDraftCanBeReadByAnotherProjectMemberButOnlyActorCanResume() {
        var first=chain(FAILED);var failed=new SourceAnalysisChainRepository.Chain(id,PROJECT,first.confirmationId(),actor,1,FAILED,first.input(),first.reportGuard(),"SOURCE_CHAIN_REPORT_FAILED");
        when(chains.find(PROJECT,id)).thenReturn(Optional.of(failed));UUID viewer=UUID.randomUUID();
        var response=service.get(PROJECT,id,viewer,true);assertThat(response).containsEntry("canResume",false).containsEntry("reasonCode","SOURCE_CHAIN_REPORT_FAILED");
        assertThat(response.get("messageEn")).isNotNull();assertThat(service.get(PROJECT,id,actor,false)).containsEntry("canResume",true);
        when(chains.find(PROJECT,id)).thenReturn(Optional.of(chain(SUCCEEDED)));
        assertThatThrownBy(()->service.resume(PROJECT,id,actor,false,1,"key")).extracting("code").isEqualTo("SOURCE_CHAIN_CHANGED");
        when(chains.find(PROJECT,id)).thenReturn(Optional.empty());assertThatThrownBy(()->service.get(PROJECT,id,actor,false)).extracting("code").isEqualTo("SOURCE_CHAIN_NOT_FOUND");
    }
}
