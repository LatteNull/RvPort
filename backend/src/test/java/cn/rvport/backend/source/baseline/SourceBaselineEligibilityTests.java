package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static cn.rvport.backend.source.baseline.SourceWorkspaceTests.*;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SourceBaselineEligibilityTests {
    @Test void readyIdentitySurvivesUnrelatedWorkspaceVersionButNotGenerationOrSourceChanges() {
        var repo=mock(SourceWorkspaceRepository.class);var gate=new SourceBaselineEligibility(repo);
        var ready=workspace(SourceWorkspace.State.READY,false);
        when(repo.find(PROJECT)).thenReturn(Optional.of(ready));
        var identity=gate.lockAndRequireReady(PROJECT,BASE);verify(repo).lockProject(PROJECT);
        assertThat(identity).isEqualTo(new SourceBaselineEligibility.Identity(PROJECT,BASE,A,A,1));
        when(repo.find(PROJECT)).thenReturn(Optional.of(new SourceWorkspace(PROJECT,"ARCHIVE",A,A,A,BASE,BASE,SourceWorkspace.State.READY,9,1,5,"p")));
        gate.requireUnchanged(identity);
        when(repo.find(PROJECT)).thenReturn(Optional.of(new SourceWorkspace(PROJECT,"ARCHIVE",A,A,A,BASE,BASE,SourceWorkspace.State.READY,9,2,5,"p")));
        assertThatThrownBy(()->gate.requireUnchanged(identity)).hasMessageContaining("替代");
        assertThatThrownBy(()->gate.requireReady(PROJECT,UUID.randomUUID())).hasMessageContaining("替代");
        assertThatThrownBy(()->gate.requireUnchanged(null)).hasMessageContaining("替代");
    }
    @Test void uninitializedAndAllUnstableStatesFailClosed() {
        var repo=mock(SourceWorkspaceRepository.class);var gate=new SourceBaselineEligibility(repo);
        when(repo.find(PROJECT)).thenReturn(Optional.empty());
        assertThatThrownBy(()->gate.requireReady(PROJECT,BASE)).hasMessageContaining("初始化");
        for(var state:SourceWorkspace.State.values()) {
            if(state==SourceWorkspace.State.READY) continue;
            when(repo.find(PROJECT)).thenReturn(Optional.of(workspace(state,state==SourceWorkspace.State.BASELINE_PENDING)));
            assertThatThrownBy(()->gate.requireReady(PROJECT,BASE)).isInstanceOf(cn.rvport.backend.common.error.ApiException.class);
        }
    }
}
