package cn.rvport.backend.ai.migration;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.artifact.*;
import cn.rvport.backend.source.baseline.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MigrationRunArtifactsTests {
    @TempDir Path root;
    @Test void artifactsUseCommittedTreeAndAreDeterministicAfterDirtyWorkingTreeChanges()throws Exception {
        var repo=new MigrationRepoService();var git=new ManagedSourceGit(new ManagedGitProcess());
        var storage=mock(StoredArtifactService.class);var service=new MigrationRunArtifacts(repo,git,storage);
        for(String part:List.of("baseline","input","source"))Files.createDirectories(root.resolve(part));
        Files.writeString(root.resolve("source/a.c"),"a\n");repo.initialize(root);String base=repo.commitFirstInit(root);
        Files.writeString(root.resolve("source/a.c"),"b\n");String head=repo.commitAgentFinish(root);
        Files.writeString(root.resolve("source/a.c"),"uncommitted\n");
        var run=new AiMigrationRunView(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),null,null,"SUCCEEDED",Map.of(),1,1,0,0,null,null,null,null,null);
        List<StoredArtifactCreateCommand> commands=new ArrayList<>();
        when(storage.storeImmutable(any(),isNull())).thenAnswer(call->{StoredArtifactCreateCommand command=call.getArgument(0);commands.add(command);
            return new StoredArtifactView(UUID.randomUUID(),run.projectId(),run.taskId(),command.ownerType(),run.id(),command.artifactType(),"b","o",command.contentType(),command.content().length,"sha",Map.of(),null);});
        assertThat(service.rebuild(run,root,base,head,2)).hasSize(3);
        assertThat(commands).extracting(StoredArtifactCreateCommand::artifactType).containsExactly("MIGRATION_DIFF_V2","MIGRATION_SOURCE_V2","MIGRATION_PATCH_SERIES_V2");
        assertThat(new String(commands.get(0).content())).contains("+b").doesNotContain("uncommitted");
        try(var archive=new org.apache.commons.compress.archivers.tar.TarArchiveInputStream(new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(commands.get(1).content())))) {
            assertThat(archive.getNextEntry().getName()).isEqualTo("a.c");assertThat(new String(archive.readAllBytes())).isEqualTo("b\n");
        }
        service.rebuild(run,root,base,head,2);
        for(int i=0;i<3;i++)assertThat(commands.get(i).content()).containsExactly(commands.get(i+3).content());
        assertThatThrownBy(()->service.rebuild(run,root,base,head,0)).hasMessage("MIGRATION_ARTIFACT_VERSION_INVALID");
    }
}
