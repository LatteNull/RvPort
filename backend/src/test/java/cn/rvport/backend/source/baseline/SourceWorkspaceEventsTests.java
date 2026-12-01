package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static cn.rvport.backend.source.baseline.SourceWorkspaceTests.*;
import cn.rvport.backend.task.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SourceWorkspaceEventsTests {
    @Test void emitsOnlySafeVersionedFactsAndDistinctSourceEventTypes() {
        var tasks=mock(TaskEventService.class);var events=new SourceWorkspaceEvents(tasks);var workspace=workspace(SourceWorkspace.State.BASELINE_PENDING,true);
        var session=new SourceRepairSession(UUID.randomUUID(),PROJECT,PROJECT,null,null,SourceRepairSession.Kind.AI_REVERT,A,3,2,
                SourceRepairSession.Status.PUBLISHED,OffsetDateTime.now(),"private-candidate");
        events.workspace(workspace,null,null,"编辑","Editing");events.workspace(workspace,null,session.id(),"恢复","Recovering");
        events.commit(workspace,session,A);events.baseline(workspace,A,BASE,HEAD);
        @SuppressWarnings("unchecked") ArgumentCaptor<Map<String,Object>> payload=ArgumentCaptor.forClass(Map.class);
        verify(tasks,times(4)).appendSource(eq(PROJECT),isNull(),any(),payload.capture(),anyString(),anyString());
        for(var value:payload.getAllValues()) {
            assertThat(value).containsEntry("workspaceVersion",3L).containsEntry("baselineGeneration",1L).containsEntry("headCommit",B)
                    .doesNotContainKeys("repositoryPath","candidatePath","inputIdentity");
            assertThat(value.toString()).doesNotContain("private");
        }
        assertThat(payload.getAllValues().get(0)).doesNotContainKey("sessionId");
        assertThat(payload.getAllValues().get(2)).containsEntry("origin","AI_REVERT").containsEntry("previousHeadCommit",A);
        verify(tasks).appendSource(eq(PROJECT),isNull(),eq(TaskEventType.SOURCE_BASELINE_UPDATED),any(),anyString(),anyString());
    }
}
