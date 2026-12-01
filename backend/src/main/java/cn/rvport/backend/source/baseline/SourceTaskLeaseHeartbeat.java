package cn.rvport.backend.source.baseline;

import cn.rvport.backend.worker.TaskAttemptService;
import cn.rvport.backend.worker.TaskExecutionRegistry;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** 仅为本进程仍在执行、未取消且持有实际 attempt 的任务续期，不能复活过期会话。 */
@Service
@ConditionalOnProperty(prefix="rvport.worker",name="enabled",havingValue="true")
public class SourceTaskLeaseHeartbeat {
    private final TaskExecutionRegistry running;
    private final TaskAttemptService attempts;
    private final SourceRepairRepository sessions;
    private final SourceLeaseService leases;

    public SourceTaskLeaseHeartbeat(TaskExecutionRegistry running,TaskAttemptService attempts,
            SourceRepairRepository sessions,SourceLeaseService leases) {
        this.running=running;this.attempts=attempts;this.sessions=sessions;this.leases=leases;
    }

    @Scheduled(initialDelay=10000,fixedDelay=10000)
    public void heartbeat() {
        for(var task:running.runningTaskIds()) {
            var handle=running.find(task).orElse(null);
            if(handle==null || handle.isCancellationRequested())continue;
            try {
                var session=sessions.activeTask(task,handle.runtimeHandleId()).orElse(null);
                if(session==null)continue;
                attempts.publish(task,handle.runtimeHandleId(),()->{
                    leases.heartbeatClaimed(session);return null;
                });
            } catch(RuntimeException failure) {
                LoggerFactory.getLogger(getClass()).warn("Source task lease heartbeat deferred taskId={} failureType={}",
                        task,failure.getClass().getSimpleName());
            }
        }
    }
}
