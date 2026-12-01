package cn.rvport.backend.ai.migration;

import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class MigrationPublicationRecoveryTests {
    @Test void durableJobsAreRetriedIndependentlyWithoutAnyModelInvocation() {
        var statuses=mock(MigrationStatusWriter.class);var operations=mock(MigrationRollbackRepository.class);var rollback=mock(MigrationRollbackService.class);
        var first=new MigrationStatusWriter.Pending(UUID.randomUUID(),UUID.randomUUID(),1);
        var second=new MigrationStatusWriter.Pending(UUID.randomUUID(),UUID.randomUUID(),2);
        var op=new MigrationRollbackRepository.Operation(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),"key","hash","hard","a","b",null,2,1,"PREPARING",null,null,null);
        UUID failed=UUID.randomUUID(),other=UUID.randomUUID();
        when(statuses.pending()).thenReturn(List.of(first,second));when(operations.pending()).thenReturn(List.of(op));when(statuses.failedRuns()).thenReturn(List.of(failed,other));
        doThrow(new IllegalStateException("temporarily unavailable")).when(statuses).apply(first.reportId(),first.runId(),first.version());
        doThrow(new IllegalStateException("temporarily unavailable")).when(statuses).applyFailure(failed);
        new MigrationPublicationRecovery(statuses,operations,rollback).recover();
        verify(statuses).diagnostic(first);verify(statuses).apply(second.reportId(),second.runId(),2);
        verify(rollback).continueOperation(op);verify(statuses).applyFailure(other);
    }
}
