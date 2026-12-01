package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static cn.rvport.backend.source.baseline.SourceWorkspaceTests.*;
import cn.rvport.backend.project.ProjectAccessService;
import cn.rvport.backend.report.review.CurrentFixListResolver;
import cn.rvport.backend.report.review.SourceSelection;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.jooq.JSONB;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

class SourceManualRepairServiceTests {
    @TempDir Path root;
    final ProjectAccessService access=mock(ProjectAccessService.class);
    final CurrentFixListResolver fixLists=mock(CurrentFixListResolver.class);
    final SourceWorkspaceRepository workspaces=mock(SourceWorkspaceRepository.class);
    final SourceRepairRepository sessions=mock(SourceRepairRepository.class);
    final SourceOperationRepository receipts=mock(SourceOperationRepository.class);
    final SourcePublicationRepository operations=mock(SourcePublicationRepository.class);
    final SourceLeaseService leases=mock(SourceLeaseService.class);
    final SourcePublicationService publications=mock(SourcePublicationService.class);
    final ManagedSourceGit git=mock(ManagedSourceGit.class);
    final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);
    SourceManualRepairService service;
    SourceRepairSession session;
    @BeforeEach void setup() throws Exception {
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(receipts.replay(any(),any(),any(),any(),any())).thenReturn(null);
        session=new SourceRepairSession(BASE,PROJECT,PROJECT,null,null,SourceRepairSession.Kind.MANUAL_REPAIR,A,4,3,
                SourceRepairSession.Status.ACTIVE,OffsetDateTime.now().plusMinutes(15),root.resolve("session/source").toString());
        when(sessions.find(PROJECT,BASE)).thenReturn(Optional.of(session));
        when(workspaces.find(PROJECT)).thenReturn(Optional.of(new SourceWorkspace(PROJECT,"ARCHIVE",A,A,A,BASE,BASE,
                SourceWorkspace.State.EDITING,4,1,3,root.resolve("repo.git").toString())));
        doAnswer(call->{Path target=call.getArgument(2);Files.createDirectories(target);Files.writeString(target.resolve("a.c"),"old");return null;})
                .when(git).materialize(any(),any(),any());
        service=new SourceManualRepairService(access,fixLists,workspaces,sessions,receipts,operations,leases,publications,
                new SourceManualEdits(),git,new ObjectMapper(),manager);
    }
    @Test void beginCommitsReceiptBeforePreparationAndReplaysSameSession() throws Exception {
        when(leases.claimManual(eq(PROJECT),eq(PROJECT),eq(A),eq(3L),any())).thenReturn(session);
        var request=new SourceManualRepairService.Begin(A,3,BASE);
        var result=service.begin(PROJECT,PROJECT,false,"begin",request);
        assertThat(result).containsEntry("sessionId",BASE.toString()).containsEntry("workspaceVersion",4L).doesNotContainKey("candidatePath");
        verify(fixLists).require(PROJECT,BASE);
        var order=inOrder(manager,leases,receipts);order.verify(leases).claimManual(any(),any(),any(),anyLong(),any());
        order.verify(receipts).remember(eq(PROJECT),eq(PROJECT),eq("MANUAL_BEGIN"),eq("begin"),any(),eq(result));
        order.verify(manager).commit(any());order.verify(leases).prepareManual(session);
        when(receipts.replay(eq(PROJECT),eq(PROJECT),eq("MANUAL_BEGIN"),eq("begin"),any())).thenReturn(result);
        assertThat(service.begin(PROJECT,PROJECT,false,"begin",request)).isEqualTo(result);
        verify(leases,times(1)).claimManual(any(),any(),any(),anyLong(),any());
    }
    @Test void saveValidatesAndPublishesFreshCandidateThenRemovesTemporaryFiles() throws Exception {
        var request=save("new");
        when(publications.publish(eq(session),isNull(),any(),eq("save"),any(),eq("修复"),eq("Manual source repair")))
                .thenAnswer(call->{Path path=call.getArgument(2);assertThat(Files.readString(path.resolve("a.c"))).isEqualTo("new");return Map.of("status","PUBLISHED");});
        assertThat(service.save(PROJECT,PROJECT,false,BASE,"save",request)).containsEntry("status","PUBLISHED");
        var candidate=ArgumentCaptor.forClass(Path.class);verify(git).materialize(eq(root.resolve("repo.git")),eq(A),candidate.capture());
        assertThat(candidate.getValue()).doesNotExist();verify(access).requireProjectAccess(PROJECT,PROJECT,false);
    }
    @Test void invalidFileEditNeverPublishesAndDoesNotCorruptNextSave() throws Exception {
        var request=new SourceManualRepairService.Save(A,4,"修复",null,List.of(new SourceManualEdits.Edit(SourceManualEdits.Action.DELETE,"a.c",null,"0".repeat(64),false)));
        assertThatThrownBy(()->service.save(PROJECT,PROJECT,false,BASE,"save",request)).hasMessageContaining("文件内容已变化");
        verifyNoInteractions(publications);
        try(var files=Files.list(root.resolve("session"))) { assertThat(files.toList()).isEmpty(); }
        when(publications.publish(any(),isNull(),any(),any(),any(),any(),any())).thenReturn(Map.of("status","NO_CHANGES"));
        assertThat(service.save(PROJECT,PROJECT,false,BASE,"corrected",save("old"))).containsEntry("status","NO_CHANGES");
    }
    @Test void registeredReplayRestoresPublicationWithoutApplyingEditsAgain() throws Exception {
        var request=save("new");String hash=SourceSelection.hash(new ObjectMapper().writeValueAsBytes(request));
        var prior=new SourcePublicationRepository.Operation(UUID.randomUUID(),PROJECT,BASE,"save",hash,
                SourcePublicationRepository.State.REGISTERED,JSONB.valueOf("{}"),JSONB.valueOf("{}"),null);
        when(operations.find(PROJECT,BASE,"save")).thenReturn(Optional.of(prior));
        when(publications.publish(any(),isNull(),any(),any(),any(),any(),any())).thenReturn(Map.of("status","PUBLISHED"));
        assertThat(service.save(PROJECT,PROJECT,false,BASE,"save",request)).containsEntry("status","PUBLISHED");
        verifyNoInteractions(git);verify(leases,never()).requireActive(any());
        assertThatThrownBy(()->service.save(PROJECT,PROJECT,false,BASE,"save",save("different"))).hasMessageContaining("变化");
        when(operations.find(PROJECT,BASE,"save")).thenReturn(Optional.of(new SourcePublicationRepository.Operation(prior.id(),PROJECT,BASE,"save",hash,
                SourcePublicationRepository.State.PREPARING,prior.prepared(),null,null)));
        assertThatThrownBy(()->service.save(PROJECT,PROJECT,false,BASE,"save",request)).hasMessageContaining("变化");
    }
    @Test void otherActorIncludingAdminAndStaleVersionCannotSaveOrAbort() {
        UUID other=UUID.randomUUID();
        assertThatThrownBy(()->service.save(PROJECT,other,true,BASE,"save",save("new"))).hasMessageContaining("失效");
        assertThatThrownBy(()->service.abort(PROJECT,other,true,BASE,"abort")).hasMessageContaining("失效");
        var wrong=new SourceManualRepairService.Save(B,4,"修复",null,save("new").operations());
        assertThatThrownBy(()->service.save(PROJECT,PROJECT,false,BASE,"save",wrong)).hasMessageContaining("变化");
        verifyNoInteractions(publications,git,leases);
    }
    @Test void abortIsIdempotentAndKeepsAuthenticatedOwner() {
        var result=service.abort(PROJECT,PROJECT,false,BASE,"abort");assertThat(result).containsEntry("status","ABORTED");
        when(receipts.replay(PROJECT,PROJECT,"MANUAL_ABORT","abort",BASE.toString())).thenReturn(result);
        assertThat(service.abort(PROJECT,PROJECT,false,BASE,"abort")).isEqualTo(result);verify(leases,times(1)).abort(session,null);
    }
    private SourceManualRepairService.Save save(String content) {
        return new SourceManualRepairService.Save(A,4,"修复",null,List.of(new SourceManualEdits.Edit(SourceManualEdits.Action.UPSERT,"a.c",content,
                SourceSelection.hash("old".getBytes(java.nio.charset.StandardCharsets.UTF_8)),false)));
    }
}
