package cn.rvport.backend.artifact;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.worker.TaskExecutionContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class ImmutableArtifactTests {
    ObjectStorageService storage=mock(ObjectStorageService.class);
    StoredArtifactRepository repository=mock(StoredArtifactRepository.class);
    StoredArtifactService service=new StoredArtifactService(storage,repository,new ObjectMapper());
    UUID project=UUID.randomUUID(),run=UUID.randomUUID();
    StoredArtifactCreateCommand command=new StoredArtifactCreateCommand(project,null,StoredArtifactOwnerType.AI_MIGRATION,run,"MIGRATION_DIFF_V1","text/plain","body".getBytes(),Map.of(),"patch");
    String hash="230d8358dc8e8890b4c58deeb62912ee2f20357ae92a5cc861b98e68fe31acb5";
    StoredArtifactView view(UUID id,String digest) {return new StoredArtifactView(id,project,null,command.ownerType(),run,command.artifactType(),"bucket","object","text/plain",4,digest,Map.of(),null);}
    @Test void existingIdenticalVersionIsReplayedAndDifferentBytesCannotOverwrite() {
        var old=view(UUID.randomUUID(),hash);when(repository.findByOwner(command.ownerType(),run,command.artifactType())).thenReturn(Optional.of(old));
        assertThat(service.storeImmutable(command,null)).isEqualTo(old);verifyNoInteractions(storage);
        var changed=new StoredArtifactCreateCommand(project,null,command.ownerType(),run,command.artifactType(),"text/plain","changed".getBytes(),Map.of(),"patch");
        assertThatThrownBy(()->service.storeImmutable(changed,null)).extracting("code").isEqualTo("ARTIFACT_VERSION_CONFLICT");verifyNoInteractions(storage);
    }
    @Test void firstVersionIsFencedAndRollbackCleansOnlyNewUpload() {
        var context=mock(TaskExecutionContext.class);
        doAnswer(call->((java.util.function.Supplier<?>)call.getArgument(0)).get()).when(context).publish(any());
        when(storage.put(any(),any(),any())).thenReturn(new ObjectStoragePutResult("bucket","new-object","text/plain",4));
        when(repository.insertImmutable(any(),eq(command),any(),anyString())).thenAnswer(call->view(call.getArgument(0),call.getArgument(3)));
        TransactionSynchronizationManager.initSynchronization();
        try {
            var result=service.storeImmutable(command,context);assertThat(result.sha256()).isEqualTo(hash);
            verify(context).publish(any());verify(storage,never()).delete(any(),any());
            TransactionSynchronizationManager.getSynchronizations().forEach(sync->sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
            verify(storage).delete("bucket","new-object");
        } finally {TransactionSynchronizationManager.clearSynchronization();}
    }
    @Test void duplicateUploadIsDiscardedAndConcurrentConflictDoesNotDeleteHistory() {
        when(storage.put(any(),any(),any())).thenReturn(new ObjectStoragePutResult("bucket","duplicate","text/plain",4));
        var existing=view(UUID.randomUUID(),hash);when(repository.insertImmutable(any(),eq(command),any(),anyString())).thenReturn(existing);
        assertThat(service.storeImmutable(command,null)).isEqualTo(existing);verify(storage).delete("bucket","duplicate");
        clearInvocations(storage);when(repository.insertImmutable(any(),eq(command),any(),anyString())).thenReturn(view(UUID.randomUUID(),"different"));
        assertThatThrownBy(()->service.storeImmutable(command,null)).extracting("code").isEqualTo("ARTIFACT_VERSION_CONFLICT");
        verify(storage).delete("bucket","duplicate");verify(storage,never()).delete("bucket","object");
    }
    @Test void lostAttemptCannotRegisterAndUploadIsRemoved() {
        var context=mock(TaskExecutionContext.class);when(context.publish(any())).thenThrow(new IllegalStateException("lost attempt"));
        when(storage.put(any(),any(),any())).thenReturn(new ObjectStoragePutResult("bucket","new-object","text/plain",4));
        assertThatThrownBy(()->service.storeImmutable(command,context)).hasMessage("lost attempt");verify(repository,never()).insertImmutable(any(),any(),any(),any());
        verify(storage).delete("bucket","new-object");
    }
}
