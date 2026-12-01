package cn.rvport.backend.source.baseline;

import static org.mockito.Mockito.*;
import java.util.*;
import org.jooq.JSONB;
import org.junit.jupiter.api.Test;

class SourceWorkspaceRecoveryTests {
    @Test void oneBrokenProjectCannotPreventOtherRegisteredPublicationsAndSessionRecovery() {
        var repository=mock(SourcePublicationRepository.class);var publications=mock(SourcePublicationService.class);var leases=mock(SourceLeaseService.class);
        var first=operation();var second=operation();when(repository.recoverable(100)).thenReturn(List.of(first,second));
        doThrow(new IllegalStateException("private-path-do-not-log")).when(publications).recover(first);
        new SourceWorkspaceRecovery(repository,publications,leases).recover();verify(publications).recover(second);verify(leases).expireIdleSessions();
        when(leases.expireIdleSessions()).thenThrow(new IllegalStateException("private-path"));
        new SourceWorkspaceRecovery(repository,publications,leases).recover();verify(publications,times(2)).recover(second);
    }
    private SourcePublicationRepository.Operation operation() {return new SourcePublicationRepository.Operation(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),
            "key","hash",SourcePublicationRepository.State.REGISTERED,JSONB.valueOf("{}"),JSONB.valueOf("{}"),null);}
}
