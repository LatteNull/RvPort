package cn.rvport.backend.source.validation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.environment.EnvironmentRepository;
import cn.rvport.backend.project.runtime.ProjectRuntimeEnvironmentRepository;
import cn.rvport.backend.source.SourceRepository;
import cn.rvport.backend.source.SourceRevisionView;
import cn.rvport.backend.source.baseline.SourceWorkspace;
import cn.rvport.backend.source.baseline.SourceWorkspaceRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ValidationSourceResolverTests {
    final UUID project=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID(),operation=UUID.randomUUID(),run=UUID.randomUUID();
    final String base="a".repeat(40),head="b".repeat(40),tree="c".repeat(40);
    final SourceWorkspaceRepository workspaces=mock(SourceWorkspaceRepository.class);
    final SourceRepository sources=mock(SourceRepository.class);
    final ValidationSourceRepository publications=mock(ValidationSourceRepository.class);
    final ProjectRuntimeEnvironmentRepository runtimes=mock(ProjectRuntimeEnvironmentRepository.class);
    final EnvironmentRepository environments=mock(EnvironmentRepository.class);
    final ValidationSourceResolver resolver=new ValidationSourceResolver(workspaces,sources,publications,runtimes,environments);
    @BeforeEach void repaired() {
        workspace(SourceWorkspace.State.BASELINE_PENDING,false);
        var revision=revision(head);
        when(sources.findById(b)).thenReturn(Optional.of(revision));
        when(workspaces.revision(project,b)).thenReturn(Optional.of(new SourceWorkspaceRepository.Commit(head,base,tree,b,2,
                "AI_REPAIR",project,project,"修复","Repair")));
        publication("COMPLETED","AI_REPAIR",true);
    }
    SourceRevisionView revision(String commit) {
        return new SourceRevisionView(b,project,cn.rvport.backend.source.SourceRevisionType.ARCHIVE,"B",null,null,null,
                commit,null,"/fixed/b",null,false,project,null);
    }
    void workspace(SourceWorkspace.State state,boolean confirmed) {
        when(workspaces.find(project)).thenReturn(Optional.of(new SourceWorkspace(project,"ARCHIVE",base,
                confirmed?head:base,head,confirmed?b:a,b,state,6,confirmed?2:1,1,"/repo")));
    }
    void publication(String state,String kind,boolean mapping) {
        when(publications.publication(project,b)).thenReturn(Optional.of(new ValidationSourceRepository.Publication(
                operation,state,kind,"PUBLISHED",head,tree,b,mapping?run:null,mapping?1L:null,head,tree,mapping)));
    }
    @Test void pendingRepairIsValidationTargetWithoutConfirmingAnalysisBaseline() {
        var context=resolver.current(project);
        assertThat(context.canBuild()).isTrue();assertThat(context.baselineConfirmationRequired()).isTrue();
        assertThat(context.source().sourceRevisionId()).isEqualTo(b);assertThat(context.source().origin()).isEqualTo("AI_REPAIR");
        assertThat(context.source().migrationRunId()).isEqualTo(run);assertThat(context.source().context().sourceRevisionId()).isEqualTo(b);
        verify(workspaces,never()).confirm(any());verify(sources,never()).findActive(any());
    }
    @Test void verifyRepairRequiresCompletedPublicationAndMatchingVerificationRun() {
        when(workspaces.revision(project,b)).thenReturn(Optional.of(new SourceWorkspaceRepository.Commit(head,base,tree,b,2,
                "VERIFY_REPAIR",project,project,"验证修复","Verification repair")));
        publication("COMPLETED","VERIFY_REPAIR",false);
        assertThat(resolver.current(project).reasonCode()).isEqualTo("SOURCE_VALIDATION_PUBLICATION_INCOMPLETE");
        when(publications.verifyRepairMatches(project,operation)).thenReturn(true);
        var context=resolver.current(project);
        assertThat(context.canBuild()).isTrue();assertThat(context.baselineConfirmationRequired()).isTrue();
        assertThat(context.source().origin()).isEqualTo("VERIFY_REPAIR");
        assertThat(context.source().publicationOperationId()).isEqualTo(operation);
        assertThat(context.source().migrationRunId()).isNull();
        resolver.requireUnchanged(context.source());
        workspace(SourceWorkspace.State.READY,true);
        assertThat(resolver.current(project).source()).isEqualTo(context.source());
        publication("RECORDED","VERIFY_REPAIR",false);
        assertThat(resolver.current(project).canBuild()).isFalse();
    }
    @Test void confirmationAndLeaseVersionChangesDoNotChangeIdentity() {
        var before=resolver.current(project).source();workspace(SourceWorkspace.State.READY,true);
        assertThat(resolver.current(project).source()).isEqualTo(before);resolver.requireUnchanged(before);
        assertThat(resolver.current(project).baselineConfirmationRequired()).isFalse();
    }
    @Test void editingPreservesPublishedCandidateButBlocksNewValidation() {
        var before=resolver.current(project).source();workspace(SourceWorkspace.State.EDITING,false);
        var context=resolver.current(project);assertThat(context.source()).isEqualTo(before);assertThat(context.canBuild()).isFalse();
        assertThatThrownBy(context::requireBuild).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code()).isEqualTo("SOURCE_WORKSPACE_EDITING"));
        workspace(SourceWorkspace.State.BASELINE_PENDING,false);assertThat(resolver.current(project).source()).isEqualTo(before);
    }
    @Test void historyDoesNotBypassEditingOrRecoveryGate() {
        var history=resolver.select(project,b,ValidationSourceSnapshot.Mode.HISTORY,null);
        for(var state:java.util.List.of(SourceWorkspace.State.EDITING,SourceWorkspace.State.RECOVERY_REQUIRED)) {
            workspace(state,false);
            String code=state==SourceWorkspace.State.EDITING?"SOURCE_WORKSPACE_EDITING":"SOURCE_VALIDATION_PUBLICATION_INCOMPLETE";
            assertThatThrownBy(()->resolver.select(project,b,ValidationSourceSnapshot.Mode.HISTORY,null)).extracting("code").isEqualTo(code);
            assertThatThrownBy(()->resolver.requireUnchanged(history)).extracting("code").isEqualTo(code);
        }
        when(workspaces.find(project)).thenReturn(Optional.empty());
        assertThatThrownBy(()->resolver.requireUnchanged(history)).extracting("code").isEqualTo("BUILD_VALIDATION_IDENTITY_UNAVAILABLE");
    }
    @Test void recoveryBlocksWithoutLosingPublishedFacts() {
        workspace(SourceWorkspace.State.RECOVERY_REQUIRED,false);
        assertThat(resolver.current(project).source().sourceRevisionId()).isEqualTo(b);
        assertThat(resolver.current(project).reasonCode()).isEqualTo("SOURCE_VALIDATION_PUBLICATION_INCOMPLETE");
    }
    @Test void missingWorkspaceDoesNotFallbackToActiveRevision() {
        when(workspaces.find(project)).thenReturn(Optional.empty());
        assertThat(resolver.current(project).reasonCode()).isEqualTo("SOURCE_WORKSPACE_UNINITIALIZED");
        verifyNoInteractions(sources);
    }
    @Test void explicitOldBaselineIsNotSilentlyAccepted() {
        assertThatThrownBy(()->resolver.select(project,a,null,null)).isInstanceOfSatisfying(ApiException.class,
                e->assertThat(e.code()).isEqualTo("SOURCE_VALIDATION_SOURCE_MISMATCH"));
        assertThatThrownBy(()->resolver.select(project,b,null,"old")).isInstanceOfSatisfying(ApiException.class,
                e->assertThat(e.code()).isEqualTo("SOURCE_VALIDATION_SUPERSEDED"));
        assertThat(resolver.select(project,null,null,null).sourceRevisionId()).isEqualTo(b);
    }
    @Test void historyIsExplicitAndNeverPromotedAfterConfirmation() {
        var history=resolver.select(project,b,ValidationSourceSnapshot.Mode.HISTORY,null);
        assertThat(history.mode()).isEqualTo(ValidationSourceSnapshot.Mode.HISTORY);
        workspace(SourceWorkspace.State.READY,true);resolver.requireUnchanged(history);
        assertThat(history.mode()).isEqualTo(ValidationSourceSnapshot.Mode.HISTORY);
        assertThatThrownBy(()->resolver.select(project,null,ValidationSourceSnapshot.Mode.HISTORY,null)).isInstanceOf(ApiException.class);
    }
    @Test void pendingImportRequiresConfirmationEvenWithOldSuccess() {
        when(workspaces.revision(project,b)).thenReturn(Optional.of(new SourceWorkspaceRepository.Commit(head,base,tree,b,2,"IMPORT",project,null,"导入","Import")));
        assertThat(resolver.current(project).reasonCode()).isEqualTo("SOURCE_VALIDATION_BASELINE_REQUIRED");
        assertThat(resolver.current(project).source()).isNull();
        when(workspaces.confirmedForValidation(project,b)).thenReturn(true);workspace(SourceWorkspace.State.READY,true);
        assertThat(resolver.current(project).source().origin()).isEqualTo("BASELINE");
        verifyNoInteractions(publications);
    }
    @Test void incompletePublicationOrMissingMappingCannotBeUsed() {
        for(String state:new String[]{"REGISTERED","RECOVERY_REQUIRED","PREPARING","ABORTED"}) {
            publication(state,"AI_REPAIR",true);assertThat(resolver.current(project).canBuild()).isFalse();
        }
        publication("COMPLETED","AI_REPAIR",false);assertThat(resolver.current(project).canBuild()).isFalse();
        when(publications.publication(project,b)).thenReturn(Optional.empty());assertThat(resolver.current(project).source()).isNull();
    }
    @Test void manualPublicationDoesNotInventMigrationRun() {
        when(workspaces.revision(project,b)).thenReturn(Optional.of(new SourceWorkspaceRepository.Commit(head,base,tree,b,2,"MANUAL_REPAIR",project,null,"修复","Repair")));
        publication("COMPLETED","MANUAL_REPAIR",false);
        assertThat(resolver.current(project).source().origin()).isEqualTo("MANUAL_REPAIR");
        assertThat(resolver.current(project).source().migrationRunId()).isNull();
    }
    @Test void corruptedRevisionAndCommitAreRejected() {
        when(sources.findById(b)).thenReturn(Optional.empty());assertThat(resolver.current(project).canBuild()).isFalse();
        repaired();when(sources.findById(b)).thenReturn(Optional.of(revision(base)));assertThat(resolver.current(project).canBuild()).isFalse();
        repaired();when(workspaces.revision(project,b)).thenReturn(Optional.empty());assertThat(resolver.current(project).canBuild()).isFalse();
    }
    @Test void changedPublicationIdentityIsSupersededNotAutomaticallyReselected() {
        var frozen=resolver.current(project).source();
        when(publications.publication(project,b)).thenReturn(Optional.of(new ValidationSourceRepository.Publication(
                UUID.randomUUID(),"COMPLETED","AI_REPAIR","PUBLISHED",head,tree,b,run,2L,head,tree,true)));
        assertThatThrownBy(()->resolver.requireUnchanged(frozen)).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code()).isEqualTo("SOURCE_VALIDATION_SUPERSEDED"));
        assertThatThrownBy(()->resolver.requireUnchanged(null)).isInstanceOf(ApiException.class);
    }
    @Test void rejectsEachUnclosedOrMismatchedPublicationField() {
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        var valid=publications.publication(project,b).orElseThrow();
        for(String field:new String[]{"sessionStatus","sessionKind","commit","tree","mappedCommit","mappedTree"}) {
            var value=mapper.valueToTree(valid);((com.fasterxml.jackson.databind.node.ObjectNode)value).put(field,"wrong");
            when(publications.publication(project,b)).thenReturn(Optional.of(mapper.convertValue(value,ValidationSourceRepository.Publication.class)));
            assertThat(resolver.current(project).source()).as(field).isNull();
        }
        for(String field:new String[]{"runId","resultVersion"}) {
            var value=mapper.valueToTree(valid);((com.fasterxml.jackson.databind.node.ObjectNode)value).putNull(field);
            when(publications.publication(project,b)).thenReturn(Optional.of(mapper.convertValue(value,ValidationSourceRepository.Publication.class)));
            assertThat(resolver.current(project).canBuild()).as(field).isFalse();
        }
        for(long version:new long[]{0,-1}) {
            when(publications.publication(project,b)).thenReturn(Optional.of(new ValidationSourceRepository.Publication(operation,"COMPLETED","AI_REPAIR",
                    "PUBLISHED",head,tree,b,run,version,head,tree,true)));
            assertThat(resolver.current(project).canBuild()).isFalse();
        }
        when(publications.publication(project,b)).thenReturn(Optional.of(new ValidationSourceRepository.Publication(operation,"COMPLETED","AI_REPAIR",
                "PUBLISHED",head,tree,a,run,1L,head,tree,true)));
        assertThat(resolver.current(project).canBuild()).isFalse();
        repaired();when(workspaces.find(project)).thenReturn(Optional.of(new SourceWorkspace(project,"ARCHIVE",base,base,"d".repeat(40),a,b,
                SourceWorkspace.State.BASELINE_PENDING,6,1,1,"/repo")));
        assertThat(resolver.current(project).source()).isNull();
    }
    @Test void freezesActualEnvironmentVersionsAndRejectsChangedOrForeignEnvironment() {
        UUID sourceEnv=UUID.randomUUID(),targetEnv=UUID.randomUUID();
        when(runtimes.find(project)).thenReturn(Optional.of(new cn.rvport.backend.project.runtime.ProjectRuntimeEnvironmentView(project,sourceEnv,targetEnv,9,project,null,null)));
        var source=new cn.rvport.backend.environment.EnvironmentView(sourceEnv,project,"source",cn.rvport.backend.environment.EnvironmentRole.SOURCE_X86,
                "x86_64","localhost",22,"test",null,null,"/fixed",cn.rvport.backend.environment.EnvironmentStatus.AVAILABLE,true,null,null,project,null,null);
        when(environments.findById(sourceEnv)).thenReturn(Optional.of(source));
        var snapshot=resolver.current(project).source();
        assertThat(snapshot.environments()).containsExactly(new ValidationSourceSnapshot.Environment(sourceEnv,"SOURCE",source.configVersion()));
        assertThat(snapshot.runtimeEnvironmentVersion()).isEqualTo(9);
        when(environments.findById(targetEnv)).thenReturn(Optional.of(new cn.rvport.backend.environment.EnvironmentView(targetEnv,UUID.randomUUID(),"foreign",
                cn.rvport.backend.environment.EnvironmentRole.TARGET_RISCV,"riscv64","localhost",22,"test",null,null,"/fixed",
                cn.rvport.backend.environment.EnvironmentStatus.AVAILABLE,true,null,null,project,null,null)));
        assertThat(resolver.current(project).source()).isEqualTo(snapshot);
        when(runtimes.find(project)).thenReturn(Optional.empty());
        assertThatThrownBy(()->resolver.requireUnchanged(snapshot)).extracting("code").isEqualTo("SOURCE_VALIDATION_SUPERSEDED");
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        var value=(com.fasterxml.jackson.databind.node.ObjectNode)mapper.valueToTree(snapshot);value.putNull("mode");
        assertThatThrownBy(()->resolver.requireUnchanged(mapper.convertValue(value,ValidationSourceSnapshot.class))).extracting("code").isEqualTo("BUILD_VALIDATION_IDENTITY_UNAVAILABLE");
    }
    @Test void rejectsForeignOrUnreadableSnapshotAndAcceptsMatchingExplicitIdentity() {
        var snapshot=resolver.current(project).source();
        assertThat(resolver.select(project,b,ValidationSourceSnapshot.Mode.CURRENT,snapshot.sourceIdentity())).isEqualTo(snapshot);
        when(sources.findById(b)).thenReturn(Optional.of(new SourceRevisionView(b,UUID.randomUUID(),cn.rvport.backend.source.SourceRevisionType.ARCHIVE,
                "B",null,null,null,head,null,"/fixed",null,false,project,null)));
        assertThat(resolver.current(project).source()).isNull();
        when(sources.findById(b)).thenReturn(Optional.of(new SourceRevisionView(b,project,cn.rvport.backend.source.SourceRevisionType.ARCHIVE,
                "B",null,null,null,head,null,null,null,false,project,null)));
        assertThat(resolver.current(project).source()).isNull();
    }
}
