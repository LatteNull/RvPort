package cn.rvport.backend.source.baseline;

import static org.mockito.Mockito.*;
import static cn.rvport.backend.source.baseline.SourceWorkspaceTests.*;
import cn.rvport.backend.worker.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;

class SourceTaskLeaseHeartbeatTests {
    @Test void renewsOnlyCurrentLocalAttemptAndIsolatesFailuresAndCancelledTasks() {
        var running=mock(TaskExecutionRegistry.class);var attempts=mock(TaskAttemptService.class);
        var sessions=mock(SourceRepairRepository.class);var leases=mock(SourceLeaseService.class);
        var service=new SourceTaskLeaseHeartbeat(running,attempts,sessions,leases);
        UUID task=UUID.randomUUID(),attempt=UUID.randomUUID(),cancelled=UUID.randomUUID(),gone=UUID.randomUUID(),none=UUID.randomUUID();
        var handle=mock(RunningTaskHandle.class);when(handle.runtimeHandleId()).thenReturn(attempt);
        var cancelledHandle=mock(RunningTaskHandle.class);when(cancelledHandle.isCancellationRequested()).thenReturn(true);
        when(running.runningTaskIds()).thenReturn(new LinkedHashSet<>(List.of(gone,cancelled,task,none)));
        when(running.find(task)).thenReturn(Optional.of(handle));when(running.find(none)).thenReturn(Optional.of(handle));
        when(running.find(cancelled)).thenReturn(Optional.of(cancelledHandle));
        var session=new SourceRepairSession(UUID.randomUUID(),PROJECT,PROJECT,task,attempt,SourceRepairSession.Kind.AI_REPAIR,A,3,2,
                SourceRepairSession.Status.ACTIVE,OffsetDateTime.now().plusMinutes(1),"private");
        when(sessions.activeTask(task,attempt)).thenReturn(Optional.of(session));
        when(attempts.publish(eq(task),eq(attempt),any())).thenAnswer(call->call.getArgument(2,java.util.function.Supplier.class).get());
        service.heartbeat();verify(leases).heartbeatClaimed(session);
        verify(sessions,never()).activeTask(eq(cancelled),any());verify(sessions,never()).activeTask(eq(gone),any());
        doThrow(new TaskAttemptLostException()).when(attempts).publish(eq(task),eq(attempt),any());
        clearInvocations(leases,sessions);service.heartbeat();verifyNoInteractions(leases);verify(sessions).activeTask(none,attempt);
        when(sessions.activeTask(task,attempt)).thenThrow(new IllegalStateException("database unavailable"));
        service.heartbeat();verifyNoInteractions(leases);
    }
}
