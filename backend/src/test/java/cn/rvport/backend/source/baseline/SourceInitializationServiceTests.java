package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.config.RvPortProperties;
import cn.rvport.backend.project.ProjectAccessService;
import cn.rvport.backend.optimization.OptimizationCycleService;
import cn.rvport.backend.report.review.ReportSourceMaterializer;
import cn.rvport.backend.source.*;
import cn.rvport.backend.task.TaskEventService;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

class SourceInitializationServiceTests {
    @TempDir Path root;
    final UUID project=UUID.randomUUID(),actor=UUID.randomUUID(),oldId=UUID.randomUUID();
    final ProjectAccessService access=mock(ProjectAccessService.class);
    final SourceRepository sources=mock(SourceRepository.class);
    final SourceWorkspaceRepository workspaces=mock(SourceWorkspaceRepository.class);
    final SourceOperationRepository operations=mock(SourceOperationRepository.class);
    final ReportSourceMaterializer materializer=mock(ReportSourceMaterializer.class);
    final ManagedSourceGit git=mock(ManagedSourceGit.class);
    RvPortProperties properties;
    final OptimizationCycleService cycles=mock(OptimizationCycleService.class);
    final TaskEventService events=mock(TaskEventService.class);
    final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);
    SourceInitializationService service;
    final String commit="a".repeat(40),tree="b".repeat(40);
    @BeforeEach void setup() throws Exception {
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        properties=new RvPortProperties(new RvPortProperties.Runtime(null,null,null,root.toString()),null,null);
        service=new SourceInitializationService(access,sources,workspaces,operations,materializer,git,properties,cycles,events,manager);
        when(operations.replay(any(),any(),anyString(),anyString(),anyString())).thenReturn(null);
        when(sources.createManaged(any(),any(),anyString(),anyString(),anyString(),eq(true),eq(actor))).thenAnswer(call->{
            var origin=call.getArgument(1,SourceRevisionView.class);
            return new SourceRevisionView(call.getArgument(0),project,origin.revisionType(),"v1",null,null,null,commit,null,call.getArgument(3),null,true,actor,null);
        });
        doAnswer(call->{when(workspaces.find(project)).thenReturn(Optional.of(call.getArgument(0)));return null;})
                .when(workspaces).initialize(any(),anyString(),eq(actor),anyString(),anyString());
        when(git.importCommit(any(),any(),eq(commit),isNull())).thenReturn(new ManagedSourceGit.Prepared(commit,tree,true));
        when(git.prepare(any(),any(),isNull(),anyString())).thenReturn(new ManagedSourceGit.Prepared(commit,tree,true));
    }
    @Test void gitInitializationPreservesShaAndCreatesNewFixedRevisionWithoutChangingOldIdentity() throws Exception {
        var origin=origin(SourceRevisionType.GIT);when(sources.findActive(project)).thenReturn(Optional.of(origin));
        var response=service.initialize(project,oldId,"key",actor,false);
        assertThat(response).containsEntry("baselineCommit",commit).containsEntry("state","READY");
        assertThat(response.get("sourceRevisionId")).isNotEqualTo(oldId.toString());
        verify(git).importCommit(any(),eq(root),eq(commit),isNull());verifyNoInteractions(materializer);
        verify(operations).remember(eq(project),eq(actor),eq("INITIALIZE"),eq("key"),eq(oldId.toString()),eq(response));
        verify(sources,never()).activate(any(),eq(oldId));verify(cycles).createOrReuseActiveCycle(eq(project),any());
    }
    @Test void archiveInitializationCommitsExtractedFixedContentsAndRemovesTemporaryMaterialization() throws Exception {
        when(sources.findActive(project)).thenReturn(Optional.of(origin(SourceRevisionType.ARCHIVE)));
        Path temporary=Files.createDirectory(root.resolve("temporary")),content=Files.createDirectory(temporary.resolve("source"));
        when(materializer.prepare(any())).thenReturn(new ReportSourceMaterializer.Materialized(temporary,content,"archive-hash"));
        var result=service.initialize(project,oldId,"archive",actor,false);
        assertThat(result.get("initialCommit")).isEqualTo(commit);assertThat(temporary).doesNotExist();
        verify(git).prepare(any(),eq(content),isNull(),eq("Initial source baseline"));
    }
    @Test void replaysDoNotPrepareOrActivateAgainAndRefFailureHasExplicitRecovery() throws Exception {
        Map<String,Object> receipt=Map.of("sourceRevisionId",oldId.toString());
        var workspace=new SourceWorkspace(project,"GIT",commit,commit,commit,oldId,oldId,SourceWorkspace.State.READY,1,1,0,root.toString());
        when(operations.replay(project,actor,"INITIALIZE","key",oldId.toString())).thenReturn(receipt);
        when(workspaces.find(project)).thenReturn(Optional.of(workspace));
        assertThat(service.initialize(project,oldId,"key",actor,false)).isSameAs(receipt);
        verifyNoInteractions(sources,materializer,cycles,events);
        doThrow(new IllegalStateException("disk-failed")).when(git).alignHead(any(),any());
        assertThatThrownBy(()->service.initialize(project,oldId,"key",actor,false)).hasMessageContaining("恢复");
        verify(workspaces).changeState(workspace,SourceWorkspace.State.RECOVERY_REQUIRED);
        doNothing().when(git).alignHead(any(),any());
        var recovering=new SourceWorkspace(project,"GIT",commit,commit,commit,oldId,oldId,SourceWorkspace.State.RECOVERY_REQUIRED,2,1,0,root.toString());
        when(workspaces.find(project)).thenReturn(Optional.of(recovering));when(workspaces.changeState(recovering,SourceWorkspace.State.READY)).thenReturn(true);
        assertThat(service.initialize(project,oldId,"key",actor,false)).isSameAs(receipt);
        verify(workspaces).changeState(recovering,SourceWorkspace.State.READY);
    }
    @Test void rejectsChangedMissingOrUnauthorizedSourceBeforeGitIo() {
        assertThatThrownBy(()->service.initialize(project,null,"key",actor,false)).hasMessageContaining("替代");
        assertThatThrownBy(()->service.initialize(project,oldId,"key",actor,false)).hasMessageContaining("替代");
        when(sources.findActive(project)).thenReturn(Optional.of(origin(SourceRevisionType.GIT)));
        assertThatThrownBy(()->service.initialize(project,UUID.randomUUID(),"key",actor,false)).hasMessageContaining("替代");
        doThrow(new IllegalStateException("denied")).when(access).requireProjectAccess(project,actor,false);
        assertThatThrownBy(()->service.initialize(project,oldId,"key",actor,false)).hasMessage("denied");verifyNoInteractions(git);
    }
    private SourceRevisionView origin(SourceRevisionType type) {
        return new SourceRevisionView(oldId,project,type,"v1",null,null,"main",commit,null,root.toString(),null,true,actor,null);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"editing","later-lease","later-head","later-recovery","missing"})
    void initializationReplayNeverRewindsAWorkspaceThatHasMovedOn(String state)throws Exception {
        var receipt=Map.<String,Object>of("state","READY");when(operations.replay(any(),any(),any(),any(),any())).thenReturn(receipt);
        String head=state.equals("later-head")?tree:commit;
        var status=state.equals("editing")?SourceWorkspace.State.EDITING:state.equals("later-recovery")?SourceWorkspace.State.RECOVERY_REQUIRED:
                state.equals("later-head")?SourceWorkspace.State.BASELINE_PENDING:SourceWorkspace.State.READY;
        var workspace=new SourceWorkspace(project,"GIT",commit,commit,head,oldId,oldId,status,5,1,state.equals("later-head")?0:1,root.toString());
        when(workspaces.find(project)).thenReturn(state.equals("missing")?Optional.empty():Optional.of(workspace));
        if(state.equals("later-recovery") || state.equals("missing"))assertThatThrownBy(()->service.initialize(project,oldId,"key",actor,false))
                .extracting("code").isEqualTo("SOURCE_WORKSPACE_RECOVERY_REQUIRED");
        else assertThat(service.initialize(project,oldId,"key",actor,false)).isSameAs(receipt);
        verifyNoInteractions(git,sources,materializer);verify(workspaces,never()).changeState(any(),any());
    }
    @Test void concurrentReceiptAndChangedRecoveryVersionDoNotInitializeTwice()throws Exception {
        var receipt=Map.<String,Object>of("state","READY");
        var ready=new SourceWorkspace(project,"GIT",commit,commit,commit,oldId,oldId,SourceWorkspace.State.READY,1,1,0,root.toString());
        when(sources.findActive(project)).thenReturn(Optional.of(origin(SourceRevisionType.GIT)));
        when(workspaces.find(project)).thenReturn(Optional.empty(),Optional.of(ready));
        when(operations.replay(any(),any(),any(),any(),any())).thenReturn(null,receipt);
        assertThat(service.initialize(project,oldId,"key",actor,false)).isSameAs(receipt);verify(sources,never()).clearActive(any());
        var recovering=new SourceWorkspace(project,"GIT",commit,commit,commit,oldId,oldId,SourceWorkspace.State.RECOVERY_REQUIRED,2,1,0,root.toString());
        when(workspaces.find(project)).thenReturn(Optional.of(recovering),Optional.of(ready));
        assertThatThrownBy(()->service.initialize(project,oldId,"key",actor,false)).extracting("code").isEqualTo("SOURCE_WORKSPACE_CHANGED");
        when(workspaces.find(project)).thenReturn(Optional.of(recovering));
        assertThatThrownBy(()->service.initialize(project,oldId,"key",actor,false)).extracting("code").isEqualTo("SOURCE_WORKSPACE_CHANGED");
    }
    @Test void missingGitCheckoutOrCrossProjectOriginCannotBecomeBaseline()throws Exception {
        var foreign=new SourceRevisionView(oldId,UUID.randomUUID(),SourceRevisionType.GIT,null,null,null,null,commit,null,root.toString(),null,true,actor,null);
        when(sources.findActive(project)).thenReturn(Optional.of(foreign));
        assertThatThrownBy(()->service.initialize(project,oldId,"key",actor,false)).extracting("code").isEqualTo("SOURCE_INPUT_SUPERSEDED");
        when(sources.findActive(project)).thenReturn(Optional.of(new SourceRevisionView(oldId,project,SourceRevisionType.GIT,null,null,null,null,commit,null,null,null,true,actor,null)));
        assertThatThrownBy(()->service.initialize(project,oldId,"key",actor,false)).hasMessage("SOURCE_COMMIT_UNAVAILABLE");
        verify(sources,never()).clearActive(any());verify(workspaces,never()).initialize(any(),any(),any(),any(),any());
    }
}
