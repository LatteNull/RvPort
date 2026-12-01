package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static cn.rvport.backend.source.baseline.SourceWorkspaceTests.*;
import cn.rvport.backend.analysis.AnalysisInputPlan;
import cn.rvport.backend.kb.*;
import cn.rvport.backend.modelprofile.*;
import cn.rvport.backend.optimization.OptimizationCycleService;
import cn.rvport.backend.project.ProjectAccessService;
import cn.rvport.backend.source.*;
import cn.rvport.backend.task.TaskEventService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

class SourceBaselineConfirmationServiceTests {
    final ProjectAccessService access=mock(ProjectAccessService.class);
    final SourceWorkspaceRepository workspaces=mock(SourceWorkspaceRepository.class);
    final SourceBaselineConfirmationRepository confirmations=mock(SourceBaselineConfirmationRepository.class);
    final SourceRepository sources=mock(SourceRepository.class);
    final KbScanService kb=mock(KbScanService.class);
    final ModelProfileService models=mock(ModelProfileService.class);
    final OptimizationCycleService cycles=mock(OptimizationCycleService.class);
    final SourceWorkspaceEvents events=mock(SourceWorkspaceEvents.class);
    final TaskEventService taskEvents=mock(TaskEventService.class);
    final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);
    SourceBaselineConfirmationService service;
    SourceWorkspace workspace;
    @BeforeEach void setup() {
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(confirmations.replay(any(),any(),any(),any())).thenReturn(null);
        workspace=new SourceWorkspace(PROJECT,"ARCHIVE",A,A,B,BASE,HEAD,SourceWorkspace.State.BASELINE_PENDING,3,1,2,"private");
        when(workspaces.find(PROJECT)).thenReturn(Optional.of(workspace));when(workspaces.confirm(workspace)).thenReturn(true);
        var revision=new SourceRevisionView(HEAD,PROJECT,SourceRevisionType.ARCHIVE,"v2",null,null,null,B,null,"private",null,false,PROJECT,null);
        when(sources.findById(HEAD)).thenReturn(Optional.of(revision));when(sources.activate(PROJECT,HEAD)).thenReturn(revision);
        service=new SourceBaselineConfirmationService(access,workspaces,confirmations,sources,kb,models,cycles,events,taskEvents,new ObjectMapper(),manager);
    }
    @Test void noneMovesBaselineWithoutSchedulingAndPreservesInitialIdentity() {
        var result=service.confirm(PROJECT,PROJECT,false,"confirm",request(SourceBaselineConfirmationService.Mode.NONE));
        assertThat(result).containsEntry("baselineCommit",B).containsEntry("sourceRevisionId",HEAD).containsEntry("baselineGeneration",2L).containsEntry("chainId",null);
        verifyNoInteractions(kb,models);verify(confirmations,never()).createChain(any(),any(),any(),any(),any(),any());
        var updated=ArgumentCaptor.forClass(SourceWorkspace.class);verify(events).baseline(updated.capture(),eq(A),any(),isNull());
        assertThat(updated.getValue().initialCommit()).isEqualTo(A);assertThat(updated.getValue().canAnalyze()).isTrue();
        var order=inOrder(sources,workspaces,events);order.verify(workspaces).confirm(workspace);order.verify(sources).clearActive(PROJECT);
        order.verify(sources).activate(PROJECT,HEAD);order.verify(events).baseline(any(),eq(A),any(),isNull());
    }
    @Test void automaticModeFreezesNormalizedKbInputsAndOriginalActorWithDurableFirstStep() {
        var identity=AnalysisInputPlan.Identity.of("cpp,c","x86_64","riscv64",Map.of("mode","ALL","paths",List.of()),List.of("build"),"rules-digest");
        var options=new KbScanService.ResolvedOptions(identity,null,identity.scanScope(),identity.excludePaths());
        when(kb.resolveOptions(null)).thenReturn(options);var guard=Map.<String,Object>of("generationSequence",7L);
        when(confirmations.reportGuard(PROJECT)).thenReturn(guard);
        var result=service.confirm(PROJECT,PROJECT,false,"confirm",request(SourceBaselineConfirmationService.Mode.KB_STANDARD));
        assertThat(result.get("chainId")).isNotNull();assertThat(result.get("scanOptions")).isEqualTo(options);
        @SuppressWarnings("unchecked") ArgumentCaptor<Map<String,Object>> input=ArgumentCaptor.forClass(Map.class);
        verify(confirmations).createChain(eq((UUID)result.get("chainId")),eq(PROJECT),eq((UUID)result.get("confirmationId")),eq(PROJECT),input.capture(),eq(guard));
        assertThat(input.getValue()).containsEntry("configurationUserId",PROJECT).containsEntry("modelExecution",null);
        assertThat((SourceBaselineEligibility.Identity)input.getValue().get("sourceBaseline")).isEqualTo(new SourceBaselineEligibility.Identity(PROJECT,HEAD,B,B,2));
    }
    @Test void missingAiConfigurationOrInvalidOptionsDoesNotMoveBaseline() {
        assertThatThrownBy(()->service.confirm(PROJECT,PROJECT,false,"ai",request(SourceBaselineConfirmationService.Mode.KB_AI_ENHANCED)))
                .hasMessageContaining("个人报告复核");
        verify(workspaces,never()).confirm(any());verify(sources,never()).clearActive(any());verifyNoInteractions(events);
        when(kb.resolveOptions(null)).thenThrow(new IllegalArgumentException("bad-language"));
        assertThatThrownBy(()->service.confirm(PROJECT,PROJECT,false,"invalid",request(SourceBaselineConfirmationService.Mode.KB_STANDARD)))
                .hasMessageContaining("参数不正确");
        verify(confirmations,never()).create(any(),any(),any(),any(),any(),any(),any(),any());
    }
    @Test void receiptReplayDoesNotRevalidateModelOrMoveNewerBaseline() {
        var response=Map.<String,Object>of("baselineCommit",B,"confirmationId",UUID.randomUUID());
        when(confirmations.replay(eq(PROJECT),eq(PROJECT),eq("confirm"),any())).thenReturn(response);
        assertThat(service.confirm(PROJECT,PROJECT,false,"confirm",request(SourceBaselineConfirmationService.Mode.KB_AI_ENHANCED))).isSameAs(response);
        verifyNoInteractions(workspaces,kb,models,events,sources);
    }
    @Test void changedHeadVersionOrBaselineNeverActivatesAnotherRevision() {
        for(var request:List.of(new SourceBaselineConfirmationService.Request(A,A,3,SourceBaselineConfirmationService.Mode.NONE,null),
                new SourceBaselineConfirmationService.Request(B,B,3,SourceBaselineConfirmationService.Mode.NONE,null),
                new SourceBaselineConfirmationService.Request(B,A,2,SourceBaselineConfirmationService.Mode.NONE,null)))
            assertThatThrownBy(()->service.confirm(PROJECT,PROJECT,false,"confirm",request)).hasMessageContaining("变化");
        verify(sources,never()).activate(any(),any());
        when(workspaces.confirm(workspace)).thenReturn(false);
        assertThatThrownBy(()->service.confirm(PROJECT,PROJECT,false,"confirm",request(SourceBaselineConfirmationService.Mode.NONE))).hasMessageContaining("变化");
        verify(sources,never()).clearActive(any());
    }
    private SourceBaselineConfirmationService.Request request(SourceBaselineConfirmationService.Mode mode) {
        return new SourceBaselineConfirmationService.Request(B,A,3,mode,null);
    }
    @Test void invalidConfirmationBodiesAreRejectedBeforeAnyWrite() {
        var options=new SourceBaselineConfirmationService.ScanOptions(null,"c","x86_64",null,List.of());
        for(var request:Arrays.asList(null,new SourceBaselineConfirmationService.Request(B,A,3,null,null),
                new SourceBaselineConfirmationService.Request(B,A,3,SourceBaselineConfirmationService.Mode.NONE,options),
                new SourceBaselineConfirmationService.Request(B,A,0,SourceBaselineConfirmationService.Mode.NONE,null)))
            assertThatThrownBy(()->service.confirm(PROJECT,PROJECT,false,"key",request)).extracting("code").isEqualTo("SOURCE_REQUEST_INVALID");
        verifyNoInteractions(workspaces,sources,models,confirmations,events);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"missing-model","disabled","model","url","key","runtime","executable","valid"})
    void aiModeRequiresCompletePersonalConfigurationAndFreezesIt(String fault) {
        var runtime=new cn.rvport.backend.jooq.tables.records.AgentRuntimesRecord();runtime.setId(UUID.randomUUID());
        runtime.setAgentType("CODEX");runtime.setExecutablePath(fault.equals("executable")?" ":"codex");
        var profile=new cn.rvport.backend.jooq.tables.records.ModelProfilesRecord();profile.setId(UUID.randomUUID());profile.setOwnerUserId(PROJECT);
        var model=fault.equals("missing-model")?null:new cn.rvport.backend.codexprovider.CodexProviderResolvedConfig(!fault.equals("disabled"),"codex",
                cn.rvport.backend.codexprovider.CodexProviderType.OPENAI_COMPATIBLE,fault.equals("url")?null:"http://fixture.invalid",fault.equals("model")?"":"fixture",
                cn.rvport.backend.codexprovider.CodexProviderWireApi.CHAT,fault.equals("key")?" ":"fake-key",60,1800);
        var config=new cn.rvport.backend.agentruntime.AgentModelRuntimeConfig(fault.equals("runtime")?null:runtime,profile,model);
        when(models.resolveAgentForStage(ModelProfileStage.REPORT_AI_REVIEW,PROJECT)).thenReturn(config);
        if(!fault.equals("valid")) {
            assertThatThrownBy(()->service.confirm(PROJECT,PROJECT,false,"ai",request(SourceBaselineConfirmationService.Mode.KB_AI_ENHANCED)))
                    .extracting("code").isEqualTo("REPORT_AI_MODEL_NOT_CONFIGURED");
            verify(workspaces,never()).confirm(any());verifyNoInteractions(events);return;
        }
        var options=new SourceBaselineConfirmationService.ScanOptions("rules-v1","c","x86_64",null,List.of("build"));
        var result=service.confirm(PROJECT,PROJECT,false,"ai",new SourceBaselineConfirmationService.Request(B,A,3,SourceBaselineConfirmationService.Mode.KB_AI_ENHANCED,options));
        @SuppressWarnings("unchecked") ArgumentCaptor<Map<String,Object>> input=ArgumentCaptor.forClass(Map.class);
        verify(confirmations).createChain(eq((UUID)result.get("chainId")),eq(PROJECT),any(),eq(PROJECT),input.capture(),any());
        assertThat(input.getValue().get("modelExecution")).isEqualTo(ModelExecutionSelection.from(PROJECT,config));
        verify(kb).resolveOptions(new KbScanRequest(null,"rules-v1","c","x86_64",null,List.of("build")));
    }
    @Test void concurrentReplayAndMissingOrForeignRevisionCannotSwitchActiveSource() {
        var response=Map.<String,Object>of("confirmationId",UUID.randomUUID());
        when(confirmations.replay(any(),any(),any(),any())).thenReturn(null,response);
        assertThat(service.confirm(PROJECT,PROJECT,false,"key",request(SourceBaselineConfirmationService.Mode.NONE))).isSameAs(response);
        verify(workspaces,never()).confirm(any());
        when(confirmations.replay(any(),any(),any(),any())).thenReturn(null);
        when(sources.findById(HEAD)).thenReturn(Optional.empty());
        assertThatThrownBy(()->service.confirm(PROJECT,PROJECT,false,"key",request(SourceBaselineConfirmationService.Mode.NONE))).extracting("code").isEqualTo("SOURCE_INPUT_SUPERSEDED");
        for(var revision:List.of(new SourceRevisionView(HEAD,UUID.randomUUID(),SourceRevisionType.ARCHIVE,null,null,null,null,B,null,"private",null,false,PROJECT,null),
                new SourceRevisionView(HEAD,PROJECT,SourceRevisionType.ARCHIVE,null,null,null,null,A,null,"private",null,false,PROJECT,null))) {
            when(sources.findById(HEAD)).thenReturn(Optional.of(revision));
            assertThatThrownBy(()->service.confirm(PROJECT,PROJECT,false,"key",request(SourceBaselineConfirmationService.Mode.NONE))).extracting("code").isEqualTo("SOURCE_INPUT_SUPERSEDED");
        }
        verify(sources,never()).clearActive(any());
    }
}
