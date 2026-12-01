package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static cn.rvport.backend.source.baseline.SourceWorkspaceTests.*;
import cn.rvport.backend.project.ProjectAccessService;
import cn.rvport.backend.report.review.SourceSelection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;

class SourceCommitFilesTests {
    final ProjectAccessService access=mock(ProjectAccessService.class);
    final SourceWorkspaceRepository repository=mock(SourceWorkspaceRepository.class);
    final ManagedSourceGit git=mock(ManagedSourceGit.class);
    final SourceCommitFiles service=new SourceCommitFiles(access,repository,git);
    final String blob="c".repeat(40),tree="d".repeat(40);
    @BeforeEach void setup() {
        when(repository.find(PROJECT)).thenReturn(Optional.of(new SourceWorkspace(PROJECT,"ARCHIVE",A,A,B,BASE,HEAD,
                SourceWorkspace.State.BASELINE_PENDING,3,1,1,"private-repository")));
        when(repository.commit(PROJECT,A)).thenReturn(Optional.of(new SourceWorkspaceRepository.Commit(A,null,tree,BASE,1,"IMPORT",PROJECT,null,"初始","Initial")));
        when(git.tree(Path.of("private-repository"),A)).thenReturn(tree);
        when(git.entries(Path.of("private-repository"),A)).thenReturn(List.of(new ManagedSourceGit.Entry("src/a.c","100644",blob),
                new ManagedSourceGit.Entry("README","100644",B)));
    }
    @Test void fixedTreeBrowsingSupportsDirectoriesKeywordAndHistoryWhileHeadIsPending() {
        var top=service.files(PROJECT,A,PROJECT,false,null,null,1,1);
        assertThat(top.total()).isEqualTo(2);assertThat(top.hasMore()).isTrue();assertThat(top.items().getFirst()).containsEntry("path","README");
        var children=service.files(PROJECT,A,PROJECT,false,SourceCommitFiles.key(PROJECT,A,"src",true),null,1,100);
        assertThat(children.items()).hasSize(1);assertThat(children.items().getFirst()).containsEntry("blobHash",blob).doesNotContainKey("repositoryPath");
        assertThat(service.files(PROJECT,A,PROJECT,false,null,"A.C",1,100).items()).hasSize(1);
        assertThatThrownBy(()->service.files(PROJECT,A,PROJECT,false,SourceCommitFiles.key(PROJECT,B,"src",true),null,1,100)).hasMessageContaining("不存在");
        verify(git,never()).blob(any(),any()); // 树浏览只读取固定树，不读取任何正文。
    }
    @Test void contextUsesBlobHashAndAbsoluteLineNumbersAcrossPageBoundary() {
        String text=String.join("\n",java.util.stream.IntStream.rangeClosed(1,600).mapToObj(i->"line "+i).toList());byte[] bytes=text.getBytes(StandardCharsets.UTF_8);
        when(git.blob(any(),eq(blob))).thenReturn(bytes);
        var context=service.context(PROJECT,A,SourceCommitFiles.key(PROJECT,A,"src/a.c",false),PROJECT,false,501,100);
        assertThat(context).containsEntry("startLine",501).containsEntry("endLine",600).containsEntry("hasMore",false).containsEntry("contentHash",SourceSelection.hash(bytes));
        assertThat((List<?>)context.get("lines")).hasSize(100);assertThat(context.get("sourceRevisionId")).isEqualTo(BASE);
        assertThatThrownBy(()->service.context(PROJECT,A,SourceCommitFiles.key(PROJECT,B,"src/a.c",false),PROJECT,false,1,100)).hasMessageContaining("不存在");
        assertThatThrownBy(()->service.context(PROJECT,A,SourceCommitFiles.key(PROJECT,A,"src/a.c",false),PROJECT,false,601,100)).hasMessageContaining("范围");
    }
    @Test void binaryMalformedEmptyAndOversizedContentsHaveExplicitSemantics() {
        String key=SourceCommitFiles.key(PROJECT,A,"src/a.c",false);
        when(git.blob(any(),eq(blob))).thenReturn(new byte[]{0,1});assertThat(service.context(PROJECT,A,key,PROJECT,false,1,200)).containsEntry("reasonCode","BINARY_FILE");
        when(git.blob(any(),eq(blob))).thenReturn(new byte[]{(byte)0xff});assertThat(service.context(PROJECT,A,key,PROJECT,false,1,200)).containsEntry("reasonCode","INVALID_UTF8");
        when(git.blob(any(),eq(blob))).thenReturn(new byte[0]);assertThat(service.context(PROJECT,A,key,PROJECT,false,1,200)).containsEntry("contextAvailable",true).containsEntry("totalLines",0);
        when(git.blob(any(),eq(blob))).thenReturn(new byte[10*1024*1024+1]);assertThat(service.context(PROJECT,A,key,PROJECT,false,1,200)).containsEntry("reasonCode","FILE_TOO_LARGE");
        when(git.blob(any(),eq(blob))).thenReturn("x".repeat(1024*1024+1).getBytes(StandardCharsets.UTF_8));
        assertThat(service.context(PROJECT,A,key,PROJECT,false,1,200)).containsEntry("reasonCode","SOURCE_CONTEXT_RESPONSE_TOO_LARGE");
    }
    @Test void unregisteredCommitsPermissionsInvalidRangesAndMissingObjectsFailClosed() {
        assertThatThrownBy(()->service.files(PROJECT,"HEAD",PROJECT,false,null,null,1,100)).hasMessageContaining("标识");
        assertThatThrownBy(()->service.files(PROJECT,B,PROJECT,false,null,null,1,100)).hasMessageContaining("不存在");
        for(int[] range:new int[][]{{0,1},{1,0},{1,501}})assertThatThrownBy(()->service.context(PROJECT,A,"file",PROJECT,false,range[0],range[1])).hasMessageContaining("范围");
        for(int[] range:new int[][]{{0,1},{1,0},{1,501}})assertThatThrownBy(()->service.files(PROJECT,A,PROJECT,false,null,null,range[0],range[1])).hasMessageContaining("范围");
        when(git.tree(any(),eq(A))).thenReturn("wrong");assertThatThrownBy(()->service.files(PROJECT,A,PROJECT,false,null,null,1,100)).hasMessageContaining("校验失败");
        when(git.tree(any(),eq(A))).thenThrow(new IllegalStateException("missing-object"));assertThatThrownBy(()->service.files(PROJECT,A,PROJECT,false,null,null,1,100)).hasMessageContaining("校验失败");
        clearInvocations(repository,git);doThrow(new IllegalStateException("denied")).when(access).requireProjectAccess(PROJECT,PROJECT,false);
        assertThatThrownBy(()->service.files(PROJECT,A,PROJECT,false,null,null,1,100)).hasMessage("denied");verifyNoInteractions(repository,git);
    }
}
