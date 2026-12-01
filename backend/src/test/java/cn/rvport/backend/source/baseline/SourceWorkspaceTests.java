package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import cn.rvport.backend.common.error.ApiException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SourceWorkspaceTests {
    static final UUID PROJECT=UUID.randomUUID(), BASE=UUID.randomUUID(), HEAD=UUID.randomUUID();
    static final String A="a".repeat(40), B="b".repeat(40);
    static SourceWorkspace workspace(SourceWorkspace.State state, boolean pending) {
        return new SourceWorkspace(PROJECT,"ARCHIVE",A,A,pending?B:A,BASE,pending?HEAD:BASE,state,3,1,2,"private/repo");
    }

    @Test void eligibilityUsesRegisteredStateAndFixedRevision() {
        for (var state : SourceWorkspace.State.values()) {
            var workspace=workspace(state,state!=SourceWorkspace.State.READY);
            assertThat(workspace.hasPendingBaseline()).isEqualTo(state!=SourceWorkspace.State.READY);
            assertThat(workspace.canAnalyze()).isEqualTo(state==SourceWorkspace.State.READY);
            assertThat(workspace.canConfirm()).isEqualTo(state==SourceWorkspace.State.BASELINE_PENDING);
            if (state==SourceWorkspace.State.READY) {
                workspace.requireAnalysis(BASE); assertThat(workspace.blocker()).isNull();
                assertCode(()->workspace.requireAnalysis(HEAD),"SOURCE_INPUT_SUPERSEDED");
            } else assertCode(()->workspace.requireAnalysis(BASE),workspace.blocker());
        }
        assertThat(workspace(SourceWorkspace.State.EDITING,false).hasPendingBaseline()).isFalse();
    }

    @Test void confirmationChecksAllExpectedFactsAndState() {
        var pending=workspace(SourceWorkspace.State.BASELINE_PENDING,true);
        pending.requireConfirmation(B,A,3);
        assertCode(()->pending.requireConfirmation(A,A,3),"SOURCE_WORKSPACE_CHANGED");
        assertCode(()->pending.requireConfirmation(B,A,2),"SOURCE_WORKSPACE_CHANGED");
        assertCode(()->pending.requireConfirmation(B,B,3),"SOURCE_WORKSPACE_CHANGED");
        assertCode(()->workspace(SourceWorkspace.State.READY,false).requireConfirmation(A,A,3),"BASELINE_ALREADY_CURRENT");
        for(var state: new SourceWorkspace.State[]{SourceWorkspace.State.EDITING,SourceWorkspace.State.RECOVERY_REQUIRED}) {
            var blocked=workspace(state,true);
            assertCode(()->blocked.requireConfirmation(B,A,3),blocked.blocker());
        }
    }

    @Test void shaGrammarRejectsGitExpressionsAndAcceptsBothObjectFormats() {
        SourceWorkspace.requireCommit(A); SourceWorkspace.requireCommit("a".repeat(64));
        for(String invalid:new String[]{null,"HEAD","HEAD~1","-x","A".repeat(40),"a".repeat(39),"a".repeat(41)})
            assertCode(()->SourceWorkspace.requireCommit(invalid),"SOURCE_REQUEST_INVALID");
    }

    @Test void invalidPersistedStateFailsClosed() {
        assertThatThrownBy(()->workspace(SourceWorkspace.State.READY,true)).hasMessage("SOURCE_WORKSPACE_INVALID");
        assertThatThrownBy(()->workspace(SourceWorkspace.State.BASELINE_PENDING,false)).hasMessage("SOURCE_WORKSPACE_INVALID");
        for(var origin:new String[]{null,"OTHER"}) assertThatThrownBy(()->new SourceWorkspace(PROJECT,origin,A,A,A,BASE,BASE,
                SourceWorkspace.State.READY,1,1,0,"repo")).hasMessage("SOURCE_WORKSPACE_INVALID");
        for(var numbers:new long[][]{{0,1,0},{1,0,0},{1,1,-1}})
            assertThatThrownBy(()->new SourceWorkspace(PROJECT,"GIT",A,A,A,BASE,BASE,SourceWorkspace.State.READY,
                    numbers[0],numbers[1],numbers[2],"repo")).hasMessage("SOURCE_WORKSPACE_INVALID");
        var git=new SourceWorkspace(PROJECT,"GIT",A,A,A,BASE,BASE,SourceWorkspace.State.READY,1,1,0,"repo");
        assertThat(git.canAnalyze()).isTrue();
    }

    @Test void expectedConflictsAlwaysCarryBilingualMessages() {
        for(String code:new String[]{"SOURCE_WORKSPACE_UNINITIALIZED","SOURCE_WORKSPACE_EDITING","SOURCE_BASELINE_PENDING",
                "SOURCE_WORKSPACE_RECOVERY_REQUIRED","BASELINE_ALREADY_CURRENT","SOURCE_INPUT_SUPERSEDED",
                "SOURCE_REPAIR_LEASE_LOST","SOURCE_WORKSPACE_CHANGED"}) {
            var exception=SourceWorkspace.conflict(code);
            assertThat(exception.code()).isEqualTo(code);
            assertThat(exception.getMessage()).isNotBlank();
        }
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable action,String code) {
        assertThatThrownBy(action).isInstanceOfSatisfying(ApiException.class,ex->assertThat(ex.code()).isEqualTo(code));
    }
}
