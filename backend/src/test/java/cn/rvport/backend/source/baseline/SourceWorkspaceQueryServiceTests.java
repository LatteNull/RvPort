package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static cn.rvport.backend.source.baseline.SourceWorkspaceTests.*;
import cn.rvport.backend.project.ProjectAccessService;
import java.time.OffsetDateTime;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;

class SourceWorkspaceQueryServiceTests {
    final ProjectAccessService access=mock(ProjectAccessService.class);
    final SourceWorkspaceRepository repository=mock(SourceWorkspaceRepository.class);
    final SourceRepairRepository sessions=mock(SourceRepairRepository.class);
    final SourceWorkspaceQueryService service=new SourceWorkspaceQueryService(access,repository,sessions);
    final UUID actor=UUID.randomUUID();

    @Test void summaryIsPermissionCheckedBilingualAndNeverExposesDirectoriesOrAnotherActorsLease() {
        var absent=service.summary(PROJECT,actor,false);
        verify(access).requireProjectAccess(PROJECT,actor,false);
        assertThat(absent).containsEntry("state","UNINITIALIZED").containsEntry("canStartAnalysis",false);
        assertThat(absent).containsEntry("analysisChain",null);
        var chain=Map.<String,Object>of("chainId",UUID.randomUUID(),"status","KB_RUNNING","version",2L);
        when(repository.currentChain(PROJECT)).thenReturn(Optional.of(chain));
        assertThat(service.summary(PROJECT,actor,false).get("analysisChain")).isEqualTo(chain);
        for(var state:SourceWorkspace.State.values()) {
            var workspace=workspace(state,state==SourceWorkspace.State.BASELINE_PENDING);
            when(repository.find(PROJECT)).thenReturn(Optional.of(workspace));
            when(repository.pendingCount(workspace)).thenReturn(2L);
            var result=service.summary(PROJECT,actor,true);
            assertThat(result).containsEntry("state",state.name()).containsEntry("canGenerateReport",state==SourceWorkspace.State.READY);
            assertThat(result).doesNotContainKeys("repositoryPath","candidatePath");
            assertThat(result.get("reasonEn")==null).isEqualTo(state==SourceWorkspace.State.READY);
        }
        var own=new SourceRepairSession(UUID.randomUUID(),PROJECT,actor,null,null,SourceRepairSession.Kind.MANUAL_REPAIR,A,3,2,
                SourceRepairSession.Status.ACTIVE,OffsetDateTime.now().plusMinutes(5),"private-session");
        when(sessions.active(PROJECT)).thenReturn(Optional.of(own));
        assertThat(service.summary(PROJECT,actor,false).get("session")).isEqualTo(Map.of("sessionId",own.id(),"status",own.status(),"expiresAt",own.expiresAt()));
        assertThat(service.summary(PROJECT,UUID.randomUUID(),true).get("session")).isNull();
        doThrow(new IllegalStateException("denied")).when(access).requireProjectAccess(PROJECT,actor,false);
        clearInvocations(repository);
        assertThatThrownBy(()->service.summary(PROJECT,actor,false)).hasMessage("denied");verifyNoInteractions(repository);
    }
    @Test void cursorRetainsSnapshotWhenNewHeadArrivesAndNeverLoadsNewCommitIntoOldPage() {
        when(repository.find(PROJECT)).thenReturn(Optional.of(workspace(SourceWorkspace.State.BASELINE_PENDING,true)));
        when(repository.commit(PROJECT,B)).thenReturn(Optional.of(commit(B,3)));
        when(repository.commit(PROJECT,A)).thenReturn(Optional.of(commit(A,1)));
        when(repository.commits(PROJECT,3,4,1)).thenReturn(List.of(commit(B,3)));
        var first=service.commits(PROJECT,actor,false,null,1);
        assertThat(first.snapshotSequence()).isEqualTo(3);assertThat(first.nextCursor()).isNotNull();
        when(repository.find(PROJECT)).thenReturn(Optional.of(new SourceWorkspace(PROJECT,"ARCHIVE",A,A,"c".repeat(40),BASE,HEAD,
                SourceWorkspace.State.BASELINE_PENDING,5,1,2,"private")));
        when(repository.commits(PROJECT,3,3,1)).thenReturn(List.of(commit(A,1)));
        var second=service.commits(PROJECT,actor,false,first.nextCursor(),1);
        assertThat(second.items()).extracting(SourceWorkspaceQueryService.CommitSummary::commit).containsExactly(A);
        assertThat(first.items().getFirst().isHead()).isTrue();assertThat(first.items().getFirst().isBaseline()).isFalse();
        assertThat(second.items().getFirst().isInitial()).isTrue();assertThat(second.items().getFirst().isBaseline()).isTrue();
        assertThat(second.headCommit()).isEqualTo(B);assertThat(second.baselineCommit()).isEqualTo(A);
        assertThat(second.nextCursor()).isNull();assertThat(second.workspaceVersion()).isEqualTo(3);
        verify(repository,never()).commits(PROJECT,4,5,1);
    }
    @Test void invalidForeignAndUnavailableCursorAnchorsAreRejected() {
        when(repository.find(PROJECT)).thenReturn(Optional.of(workspace(SourceWorkspace.State.READY,false)));
        for(int limit:new int[]{0,101}) assertThatThrownBy(()->service.commits(PROJECT,actor,false,null,limit)).hasMessageContaining("分页");
        for(String raw:List.of("bad","x".repeat(1025),encode("2:"+PROJECT+":"+A+":2:1:3:20"),
                encode("1:"+UUID.randomUUID()+":"+A+":2:1:3:20"),encode("1:"+PROJECT+":"+A+":2:1:3:21"),
                encode("1:"+PROJECT+":"+A+":bad:1:3:20"),encode("1:"+PROJECT+":"+A+":0:1:3:20"),
                encode("1:"+PROJECT+":"+A+":2:0:3:20"),encode("1:"+PROJECT+":"+A+":2:3:3:20"),
                encode("1:"+PROJECT+":"+A+":2:1:0:20"),encode("1:"+PROJECT+":"+A+":2:1:4:20")))
            assertThatThrownBy(()->service.commits(PROJECT,actor,false,raw,20)).hasMessageContaining("分页");
        String valid=encode("2:"+PROJECT+":"+A+":2:1:3:20:"+A);
        assertThatThrownBy(()->service.commits(PROJECT,actor,false,valid,20)).hasMessageContaining("变化");
        when(repository.commit(PROJECT,A)).thenReturn(Optional.of(commit(A,1)));
        assertThatThrownBy(()->service.commits(PROJECT,actor,false,valid,20)).hasMessageContaining("分页");
        when(repository.commit(PROJECT,A)).thenReturn(Optional.empty());
        assertThatThrownBy(()->service.commits(PROJECT,actor,false,null,20)).hasMessageContaining("恢复");
        when(repository.find(PROJECT)).thenReturn(Optional.empty());
        assertThatThrownBy(()->service.commits(PROJECT,actor,false,null,20)).hasMessageContaining("初始化");
    }
    private String encode(String value) { return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8)); }
    private SourceWorkspaceRepository.Commit commit(String value,long sequence) {
        return new SourceWorkspaceRepository.Commit(value,null,A,BASE,sequence,"IMPORT",actor,null,"导入","Import");
    }
}
