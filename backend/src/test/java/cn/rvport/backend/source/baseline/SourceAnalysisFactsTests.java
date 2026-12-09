package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static cn.rvport.backend.source.baseline.SourceWorkspaceTests.*;
import cn.rvport.backend.workflow.*;
import cn.rvport.backend.task.*;
import cn.rvport.backend.worker.TaskExecutionContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;

class SourceAnalysisFactsTests {
    @Test void editingKeepsDomainFreshnessAndPublishedResultOnlyForUnchangedBaseline() {
        var map=Map.<String,Object>of("state","EDITING","headCommit",A,"baselineCommit",A,"baselineRevisionId",BASE);
        when(queries.facts(PROJECT,PROJECT)).thenReturn(map);
        for(var freshness:DomainLatestFreshness.values()) {
            var response=new DomainLatestResponse<>(new ProjectContextSnapshot(BASE,1L),freshness,null,"latest","published");
            var result=facts.latest(response,PROJECT,PROJECT);
            assertThat(result.freshness()).isEqualTo(freshness);
            assertThat(result.currentResult()).isEqualTo("published");
            assertThat(result.sourceWorkspace()).isSameAs(map);
        }
        when(queries.facts(PROJECT,PROJECT)).thenReturn(Map.of("state","EDITING","headCommit",B,"baselineCommit",A,"baselineRevisionId",BASE));
        var stale=facts.latest(new DomainLatestResponse<>(new ProjectContextSnapshot(BASE,1L),DomainLatestFreshness.CURRENT,null,"old","old"),PROJECT,PROJECT);
        assertThat(stale.freshness()).isEqualTo(DomainLatestFreshness.STALE);
        assertThat(stale.currentResult()).isNull();assertThat(stale.result()).isEqualTo("old");
        verifyNoInteractions(workspaces);
    }
    final SourceWorkspaceRepository workspaces=mock(SourceWorkspaceRepository.class);
    final SourceWorkspaceQueryService queries=mock(SourceWorkspaceQueryService.class);
    final SourceAnalysisFacts facts=new SourceAnalysisFacts(workspaces,queries,new ObjectMapper());
    @Test void publicationKeepsOriginalSourceWhenHeadOrBaselineChanged() {
        var context=mock(TaskExecutionContext.class);
        when(context.task()).thenReturn(new TaskView(UUID.randomUUID(),PROJECT,"KB_SCAN",TaskStatus.RUNNING,0,null,PROJECT,null,null,null,null,60,null,null,0));
        var input=SourceBaselineEligibility.identity(workspace(SourceWorkspace.State.READY,false));
        when(context.input(Map.class)).thenReturn(Map.of("sourceBaseline",input));
        for(var current:Arrays.asList(workspace(SourceWorkspace.State.READY,false),workspace(SourceWorkspace.State.EDITING,false),workspace(SourceWorkspace.State.BASELINE_PENDING,true),null)) {
            when(workspaces.find(PROJECT)).thenReturn(Optional.ofNullable(current));var summary=new LinkedHashMap<String,Object>();facts.record(context,BASE,summary);
            var saved=(Map<?,?>)summary.get("sourcePublication");assertThat(saved.get("input")).isEqualTo(input);
            assertThat(saved.get("relationshipAtPublication")).isEqualTo(current==null || current.hasPendingBaseline()?"HISTORICAL_INPUT":"CONFIRMED_BASELINE");
        }
        verify(workspaces,times(4)).lockProject(PROJECT);
    }
    @Test void malformedOrCrossProjectIdentityCannotBePublished() {
        var context=mock(TaskExecutionContext.class);when(context.task()).thenReturn(new TaskView(UUID.randomUUID(),PROJECT,"KB_SCAN",TaskStatus.RUNNING,0,null,PROJECT,null,null,null,null,60,null,null,0));
        for(var input:Arrays.asList(null,Map.of(),Map.of("sourceBaseline","bad"),
                Map.of("sourceBaseline",new SourceBaselineEligibility.Identity(UUID.randomUUID(),BASE,A,A,1)),
                Map.of("sourceBaseline",new SourceBaselineEligibility.Identity(PROJECT,HEAD,A,A,1)))) {
            when(context.input(Map.class)).thenReturn(input);
            assertThatThrownBy(()->facts.record(context,BASE,new LinkedHashMap<>())).extracting("code").isEqualTo("SOURCE_INPUT_SUPERSEDED");
        }
        verifyNoInteractions(workspaces);
    }
    @Test void latestPreservesHistoricalDataButNeverLabelsPendingHeadAsCurrent() {
        var old=new DomainLatestResponse<>(new ProjectContextSnapshot(BASE,1L),DomainLatestFreshness.CURRENT,null,"old-result","old-result");
        var ready=Map.<String,Object>of("state","READY","baselineRevisionId",BASE);when(queries.facts(PROJECT,PROJECT)).thenReturn(ready);
        assertThat(facts.latest(old,PROJECT,PROJECT).currentResult()).isEqualTo("old-result");
        for(var state:List.of("BASELINE_PENDING","EDITING","RECOVERY_REQUIRED","UNINITIALIZED")) {
            var workspace=Map.<String,Object>of("state",state);when(queries.facts(PROJECT,PROJECT)).thenReturn(workspace);
            var result=facts.latest(old,PROJECT,PROJECT);assertThat(result.result()).isEqualTo("old-result");assertThat(result.currentResult()).isNull();
            assertThat(result.sourceWorkspace()).isEqualTo(workspace);assertThat(result.freshness()).isEqualTo(DomainLatestFreshness.STALE);
            assertThat(facts.latest(DomainLatestResponse.empty(old.context()),PROJECT,PROJECT).freshness()).isEqualTo(DomainLatestFreshness.EMPTY);
        }
        when(queries.facts(PROJECT,PROJECT)).thenReturn(ready);
        assertThat(facts.latest(new DomainLatestResponse<>(null,DomainLatestFreshness.CURRENT,null,"old"),PROJECT,PROJECT).freshness()).isEqualTo(DomainLatestFreshness.STALE);
        assertThat(facts.latest(new DomainLatestResponse<>(new ProjectContextSnapshot(HEAD,1L),DomainLatestFreshness.CURRENT,null,"old"),PROJECT,PROJECT).currentResult()).isNull();
    }
    @Test void allFourLatestEndpointsExposeTheSameWorkspaceEligibility() {
        var principal=new cn.rvport.backend.security.RvPortUserPrincipal(PROJECT,"u","U",null,false,false,cn.rvport.backend.user.UserStatus.ACTIVE);
        var request=new org.springframework.mock.web.MockHttpServletRequest();
        when(queries.facts(PROJECT,PROJECT)).thenReturn(Map.of("state","UNINITIALIZED"));
        var kb=mock(cn.rvport.backend.kb.KbScanService.class);when(kb.latest(PROJECT,PROJECT,false)).thenReturn(DomainLatestResponse.empty(new ProjectContextSnapshot(BASE,1L)));
        assertThat(new cn.rvport.backend.kb.KbScanController(kb,facts).latest(principal,PROJECT,request).data().sourceWorkspace()).containsEntry("state","UNINITIALIZED");
        var specialized=mock(cn.rvport.backend.analysis.SpecializedAnalysisService.class);
        when(specialized.latest(eq(PROJECT),any(),eq(PROJECT),eq(false))).thenReturn(DomainLatestResponse.empty(new ProjectContextSnapshot(BASE,1L)));
        var controller=new cn.rvport.backend.analysis.SpecializedAnalysisController(specialized,facts);
        assertThat(controller.latestFloating(principal,PROJECT,request).data().sourceWorkspace()).containsEntry("state","UNINITIALIZED");
        assertThat(controller.latestMemory(principal,PROJECT,request).data().sourceWorkspace()).containsEntry("state","UNINITIALIZED");
        var dependency=mock(cn.rvport.backend.dependency.DependencyAnalysisService.class);when(dependency.latest(PROJECT,PROJECT,false)).thenReturn(DomainLatestResponse.empty(new ProjectContextSnapshot(BASE,1L)));
        assertThat(new cn.rvport.backend.dependency.DependencyAnalysisController(dependency,facts).latest(principal,PROJECT,request).data().sourceWorkspace()).containsEntry("state","UNINITIALIZED");
    }
}
