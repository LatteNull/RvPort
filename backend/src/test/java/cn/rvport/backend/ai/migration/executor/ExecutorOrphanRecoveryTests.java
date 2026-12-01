package cn.rvport.backend.ai.migration.executor;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.task.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class ExecutorOrphanRecoveryTests {
    TaskRuntimeHandleRepository handles=mock(TaskRuntimeHandleRepository.class);
    TaskRepository tasks=mock(TaskRepository.class);
    ExecutorContainerService.DockerCli cli=mock(ExecutorContainerService.DockerCli.class);
    ExecutorOrphanRecovery service=new ExecutorOrphanRecovery(handles,tasks,ExecutorIsolationProperties.defaults(),cli);
    UUID task=UUID.randomUUID(),attempt=UUID.randomUUID(),project=UUID.randomUUID();
    String name="rvport-executor-"+task+"-"+attempt;
    TaskRuntimeHandleView handle(TaskRuntimeHandleStatus status,UUID owner) {
        return new TaskRuntimeHandleView(attempt,owner,project,"worker",TaskRuntimeHandleType.TASK,status,null,null,null,null,null,null,null,null,null,null,null);
    }
    TaskView task(TaskStatus status) {return new TaskView(task,project,"AI_MIGRATION",status,0,null,UUID.randomUUID(),null,null,null,null,60,null,null,0);}
    @Test void activeAttemptIsUntouchedAndOldAttemptIsCleanedByExactName()throws Exception {
        when(cli.ownedNames("bridge")).thenReturn(List.of(name));when(cli.ownsContainer(name)).thenReturn(true);
        when(handles.findById(attempt)).thenReturn(Optional.of(handle(TaskRuntimeHandleStatus.ACTIVE,task)));
        when(tasks.findById(task)).thenReturn(Optional.of(task(TaskStatus.RUNNING)));
        service.recover();verify(cli,never()).runQuiet(any());
        when(handles.findById(attempt)).thenReturn(Optional.of(handle(TaskRuntimeHandleStatus.WORKER_LOST,task)));
        service.recover();verify(cli).runQuiet(List.of("docker","rm","-f",name));
    }
    @Test void unknownDeploymentForeignAttemptAndWrongLabelsCannotBeRemoved()throws Exception {
        when(cli.ownedNames("bridge")).thenReturn(List.of("foreign-container","rvport-executor-"+task,name));
        service.recover();verify(cli,never()).runQuiet(any());
        when(handles.findById(attempt)).thenReturn(Optional.of(handle(TaskRuntimeHandleStatus.CANCELLED,UUID.randomUUID())));
        when(tasks.findById(task)).thenReturn(Optional.of(task(TaskStatus.CANCELLED)));service.recover();verify(cli,never()).runQuiet(any());
        when(handles.findById(attempt)).thenReturn(Optional.of(handle(TaskRuntimeHandleStatus.ACTIVE,task)));
        when(cli.ownsContainer(name)).thenReturn(false);service.recover();verify(cli,never()).runQuiet(any());
        when(cli.ownsContainer(name)).thenReturn(true);service.recover();verify(cli).runQuiet(List.of("docker","rm","-f",name));
    }
    @Test void unavailableDaemonAndShutdownDoNotAlterUnknownResources()throws Exception {
        when(cli.ownedNames("bridge")).thenThrow(new java.io.IOException("offline"));service.recover();verifyNoInteractions(tasks,handles);
        doThrow(new InterruptedException()).when(cli).ownedNames("bridge");
        try {service.recover();assertThat(Thread.currentThread().isInterrupted()).isTrue();}finally {Thread.interrupted();}
    }
}
