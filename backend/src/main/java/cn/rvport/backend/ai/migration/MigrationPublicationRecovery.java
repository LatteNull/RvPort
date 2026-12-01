package cn.rvport.backend.ai.migration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** 仅重放已有发布事实，不重新调用模型，也不把未校验的输出视为成功。 */
@Service
@ConditionalOnProperty(prefix="rvport.worker",name="enabled",havingValue="true")
public class MigrationPublicationRecovery {
    private final MigrationStatusWriter statuses;
    private final MigrationRollbackRepository operations;
    private final MigrationRollbackService rollbacks;
    public MigrationPublicationRecovery(MigrationStatusWriter statuses,MigrationRollbackRepository operations,MigrationRollbackService rollbacks) {
        this.statuses=statuses;this.operations=operations;this.rollbacks=rollbacks;
    }
    @Scheduled(initialDelay=15000,fixedDelay=15000)
    public void recover() {
        for(var job:statuses.pending()) {
            try {statuses.apply(job.reportId(),job.runId(),job.version());}
            catch(RuntimeException failure) {statuses.diagnostic(job);}
        }
        for(var operation:operations.pending())rollbacks.continueOperation(operation);
        for(var run:statuses.failedRuns()) {
            try {statuses.applyFailure(run);}
            catch(RuntimeException error) {org.slf4j.LoggerFactory.getLogger(getClass()).warn("Migration failure projection deferred runId={} failureType={}",run,error.getClass().getSimpleName());}
        }
    }
}
