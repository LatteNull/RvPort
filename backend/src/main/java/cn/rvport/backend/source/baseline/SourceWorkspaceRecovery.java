package cn.rvport.backend.source.baseline;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(prefix="rvport.worker",name="enabled",havingValue="true")
public class SourceWorkspaceRecovery {
    private static final Logger LOG=LoggerFactory.getLogger(SourceWorkspaceRecovery.class);
    private final SourcePublicationRepository operations;
    private final SourcePublicationService publications;
    private final SourceLeaseService leases;
    public SourceWorkspaceRecovery(SourcePublicationRepository operations,SourcePublicationService publications,SourceLeaseService leases) {
        this.operations=operations;this.publications=publications;this.leases=leases;
    }
    @Scheduled(initialDelay=10000,fixedDelay=10000)
    public void recover() {
        for(var operation:operations.recoverable(100)) {
            try {publications.recover(operation);}
            catch(RuntimeException ex) {LOG.warn("Source publication recovery deferred operationId={} failureType={}",operation.id(),ex.getClass().getSimpleName());}
        }
        try {leases.expireIdleSessions();}
        catch(RuntimeException ex) {LOG.warn("Source session recovery deferred failureType={}",ex.getClass().getSimpleName());}
    }
}
