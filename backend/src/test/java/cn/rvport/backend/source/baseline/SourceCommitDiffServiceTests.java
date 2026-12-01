package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.project.ProjectAccessService;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SourceCommitDiffServiceTests {
    @TempDir Path root;
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"large","negative","invalid-utf8","missing","diff-error","long-line","multi-file-budget"})
    void unavailableContentIsExplicitWithoutLosingFileIdentity(String scenario) {
        UUID project=UUID.randomUUID(),actor=UUID.randomUUID();String a="a".repeat(40),b="b".repeat(40);
        var files=mock(SourceCommitFiles.class);var git=mock(ManagedSourceGit.class);Path repo=root.resolve("repo");
        List<ManagedSourceGit.Entry> entries=new ArrayList<>();int count=scenario.equals("multi-file-budget")?18:1;
        for(int n=0;n<count;n++)entries.add(new ManagedSourceGit.Entry("a"+n+".c","100644",String.format("%040d",n+1)));
        when(files.snapshot(project,a,actor,false)).thenReturn(new SourceCommitFiles.Snapshot(project,a,UUID.randomUUID(),repo,List.of()));
        when(files.snapshot(project,b,actor,false)).thenReturn(new SourceCommitFiles.Snapshot(project,b,UUID.randomUUID(),repo,entries));
        when(git.blobSize(any(),any())).thenReturn(scenario.equals("large")?2L*1024*1024+1:scenario.equals("negative")?-1L:2L*1024*1024);
        when(git.blob(any(),any())).thenReturn(scenario.equals("invalid-utf8")?new byte[]{(byte)0xff}:scenario.equals("multi-file-budget")?new byte[2*1024*1024]:"text".getBytes());
        if(scenario.equals("multi-file-budget")) {byte[] text=new byte[2*1024*1024];Arrays.fill(text,(byte)'a');when(git.blob(any(),any())).thenReturn(text);}
        if(scenario.equals("missing"))when(git.blob(any(),any())).thenThrow(new IllegalStateException("missing"));
        when(git.diff(any(),any(),any(),any(),any())).thenReturn("@@ -0,0 +1 @@\n+"+"x".repeat(1024*1024));
        if(scenario.equals("diff-error"))when(git.diff(any(),any(),any(),any(),any())).thenThrow(new IllegalStateException("unavailable"));
        var service=new SourceCommitDiffService(files,git);var page=service.list(project,a,b,actor,false,null,100);
        @SuppressWarnings("unchecked") var rows=(List<Map<String,Object>>)page.get("items");
        var row=rows.get(scenario.equals("multi-file-budget")?17:0);
        String expected=switch(scenario) {
            case "large"->"SOURCE_DIFF_FILE_TOO_LARGE";case "negative","multi-file-budget"->"SOURCE_DIFF_BUDGET_EXCEEDED";
            case "invalid-utf8"->"INVALID_UTF8";case "missing"->"SOURCE_CONTEXT_UNAVAILABLE";
            case "diff-error"->"SOURCE_DIFF_UNAVAILABLE";default->"SOURCE_DIFF_LINE_TOO_LARGE";
        };
        if(List.of("diff-error","long-line").contains(scenario))row=service.hunks(project,a,b,row.get("diffFileKey").toString(),actor,false,null,100);
        assertThat(row).containsEntry("contentAvailable",false).containsEntry("reasonCode",expected).containsKey("newPath").containsKey("messageEn");
    }
    @Test void invalidLimitsCrossRepositoryAndForgedCursorsCannotReadDiff() {
        var files=mock(SourceCommitFiles.class);var git=mock(ManagedSourceGit.class);var service=new SourceCommitDiffService(files,git);
        UUID project=UUID.randomUUID(),actor=UUID.randomUUID();String a="a".repeat(40),b="b".repeat(40);Path repo=root.resolve("repo");
        for(int limit:List.of(0,501))assertThatThrownBy(()->service.list(project,a,b,actor,false,null,limit)).extracting("code").isEqualTo("SOURCE_REQUEST_INVALID");
        for(int limit:List.of(0,2001))assertThatThrownBy(()->service.hunks(project,a,b,"key",actor,false,null,limit)).extracting("code").isEqualTo("SOURCE_REQUEST_INVALID");
        when(files.snapshot(project,a,actor,false)).thenReturn(new SourceCommitFiles.Snapshot(project,a,UUID.randomUUID(),repo,List.of()));
        when(files.snapshot(project,b,actor,false)).thenReturn(new SourceCommitFiles.Snapshot(project,b,UUID.randomUUID(),root.resolve("foreign"),List.of()));
        assertThatThrownBy(()->service.list(project,a,b,actor,false,null,100)).extracting("code").isEqualTo("SOURCE_WORKSPACE_RECOVERY_REQUIRED");
        when(files.snapshot(project,b,actor,false)).thenReturn(new SourceCommitFiles.Snapshot(project,b,UUID.randomUUID(),repo,List.of()));
        String identity=cn.rvport.backend.report.review.SourceSelection.hash((project+"\n"+a+"\n"+b+"\nfiles\n100").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        for(String value:List.of("%","x".repeat(257),"foreign:1",identity+":-1",identity+":1",identity+":no",identity+":1:2")) {
            String cursor=value.startsWith(identity)||value.equals("foreign:1")?Base64.getUrlEncoder().encodeToString(value.getBytes()):value;
            assertThatThrownBy(()->service.list(project,a,b,actor,false,cursor,100)).extracting("code").isEqualTo("SOURCE_REQUEST_INVALID");
        }
        verifyNoInteractions(git);
        assertThat(SourceCommitDiffService.parse("@@ -1 +1 @@\n?ignored\n+new\ndiff --git a/z b/z\n+not-a-hunk\n")).hasSize(1);
    }
    @Test void realGitDiffPinsPairsAndRenamesExactlyWithoutFollowingAttributes() throws Exception {
        var git=new ManagedSourceGit(new ManagedGitProcess());Path repository=root.resolve("repo.git"),source=Files.createDirectory(root.resolve("source"));git.initialize(repository);
        Files.writeString(source.resolve("a.c"),"one\ntwo\nthree\n");Files.writeString(source.resolve("old"),"rename");Files.writeString(source.resolve("deleted"),"gone");
        Files.writeString(source.resolve(".gitattributes"),"*.c diff=evil\n");var a=git.prepare(repository,source,null,"initial");
        Files.writeString(source.resolve("a.c"),"one\nchanged\nthree\n");Files.move(source.resolve("old"),source.resolve("new"));Files.delete(source.resolve("deleted"));Files.write(source.resolve("binary"),new byte[]{0,1});
        var b=git.prepare(repository,source,a.commit(),"repair");
        UUID project=UUID.randomUUID(),actor=UUID.randomUUID(),revision=UUID.randomUUID();var workspaces=mock(SourceWorkspaceRepository.class);
        when(workspaces.find(project)).thenReturn(Optional.of(new SourceWorkspace(project,"ARCHIVE",a.commit(),a.commit(),b.commit(),revision,revision,SourceWorkspace.State.BASELINE_PENDING,2,1,0,repository.toString())));
        for(var commit:List.of(a,b))when(workspaces.commit(project,commit.commit())).thenReturn(Optional.of(new SourceWorkspaceRepository.Commit(commit.commit(),null,commit.tree(),revision,1,"IMPORT",actor,null,"s","S")));
        var access=mock(ProjectAccessService.class);var service=new SourceCommitDiffService(new SourceCommitFiles(access,workspaces,git),git);
        var page=service.list(project,a.commit(),b.commit(),actor,false,null,100);assertThat(page.get("total")).isEqualTo(4);
        @SuppressWarnings("unchecked") var items=(List<Map<String,Object>>)page.get("items");
        assertThat(items).extracting(item->item.get("changeType")).containsExactlyInAnyOrder("MODIFIED","RENAMED","ADDED","DELETED");
        var modified=items.stream().filter(item->"a.c".equals(item.get("newPath"))).findFirst().orElseThrow();
        var first=service.hunks(project,a.commit(),b.commit(),modified.get("diffFileKey").toString(),actor,false,null,2);
        assertThat(first).containsEntry("truncated",true).containsEntry("contentAvailable",true);assertThat((List<?>)first.get("lines")).hasSize(2);
        var next=service.hunks(project,a.commit(),b.commit(),modified.get("diffFileKey").toString(),actor,false,first.get("nextCursor").toString(),2);
        assertThat(next).containsEntry("truncated",false);assertThat(next.get("lines").toString()).contains("changed","newLine=2");
        assertThatThrownBy(()->service.hunks(project,b.commit(),a.commit(),modified.get("diffFileKey").toString(),actor,false,null,2)).hasMessageContaining("不存在");
        assertThatThrownBy(()->service.hunks(project,a.commit(),b.commit(),modified.get("diffFileKey").toString(),actor,false,first.get("nextCursor").toString(),3)).hasMessageContaining("分页");
        var binary=items.stream().filter(item->"binary".equals(item.get("newPath"))).findFirst().orElseThrow();assertThat(binary).containsEntry("binary",true).containsEntry("contentAvailable",false);
        assertThat(service.hunks(project,a.commit(),b.commit(),binary.get("diffFileKey").toString(),actor,false,null,2000)).containsEntry("reasonCode","BINARY_FILE");
        var limited=service.list(project,a.commit(),b.commit(),actor,false,null,2);assertThat(limited.get("nextCursor")).isNotNull();
        assertThat(((List<?>)service.list(project,a.commit(),b.commit(),actor,false,limited.get("nextCursor").toString(),2).get("items"))).hasSize(2);
        assertThat(service.list(project,a.commit(),a.commit(),actor,false,null,100)).containsEntry("total",0).containsEntry("truncated",false);
    }
    @Test void hunkParserRetainsAbsolutePositionsAndIgnoresMetadataAndNoNewlineMarker() {
        var rows=SourceCommitDiffService.parse("diff --git a/a b/a\n--- a/a\n+++ b/a\n@@ -500,2 +501,2 @@ name\n context\n-old\n+new\n\\ No newline at end of file\n");
        assertThat(rows).hasSize(3);assertThat(rows.get(0)).containsEntry("oldLine",500).containsEntry("newLine",501);
        assertThat(rows.get(1)).containsEntry("oldLine",501).containsEntry("newLine",null);assertThat(rows.get(2)).containsEntry("oldLine",null).containsEntry("newLine",502);
    }
}
