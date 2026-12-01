package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.report.review.SourceSelection;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SourceManualEditsTests {
    @TempDir Path root;
    final SourceManualEdits service=new SourceManualEdits();
    @Test void savesCreatesAndDeletesOnlyAfterAllExpectedHashesMatch() throws Exception {
        Path a=Files.writeString(root.resolve("a.c"),"old"),b=Files.writeString(root.resolve("b.c"),"remove");
        var edit=update("a.c","修复\r\n",hash(a));
        var bad=update("b.c","bad","0".repeat(64));
        code("SOURCE_CONTENT_CHANGED",()->service.apply(root,List.of(edit,bad)));
        assertThat(Files.readString(a)).isEqualTo("old");assertThat(Files.readString(b)).isEqualTo("remove");
        service.apply(root,List.of(edit,new SourceManualEdits.Edit(SourceManualEdits.Action.DELETE,"b.c",null,hash(b),false),create("src/new.c","new")));
        assertThat(Files.readString(a)).isEqualTo("修复\r\n");assertThat(b).doesNotExist();
        assertThat(Files.readString(root.resolve("src/new.c"))).isEqualTo("new");
    }
    @Test void rejectsMalformedConflictingAndUnsafeEditsWithoutPartialWrites() throws Exception {
        Files.writeString(root.resolve("exists"),"old");Files.createDirectory(root.resolve("directory"));
        for(List<SourceManualEdits.Edit> edits:List.of(List.<SourceManualEdits.Edit>of(),Arrays.asList((SourceManualEdits.Edit)null),
                List.of(new SourceManualEdits.Edit(null,"x","x",null,true)),List.of(update("missing","new",null)),
                List.of(new SourceManualEdits.Edit(SourceManualEdits.Action.DELETE,"x",null,null,true)),
                List.of(new SourceManualEdits.Edit(SourceManualEdits.Action.UPSERT,"x","new","a".repeat(64),true)),
                List.of(create("x",null)),List.of(create("x","\ud800")),List.of(create("a","one"),create("a","two")),
                List.of(create("a","one"),create("a/b","two")),List.of(create("../escape","x")),List.of(create(".git/config","x")),
                List.of(create("directory","x")),List.of(create("exists/child","x")),
                List.of(new SourceManualEdits.Edit(SourceManualEdits.Action.DELETE,"exists","bad",hash(root.resolve("exists")),false))))
            code("SOURCE_REQUEST_INVALID",()->service.apply(root,edits));
        code("SOURCE_REQUEST_INVALID",()->service.apply(root,null));
        code("SOURCE_CONTENT_CHANGED",()->service.apply(root,List.of(create("exists","x"))));
        code("SOURCE_CONTENT_CHANGED",()->service.apply(root,List.of(update("missing","x","a".repeat(64)))));
        code("SOURCE_REQUEST_INVALID",()->service.apply(root.resolve("missing"),List.of(create("x","x"))));
        Path outside=Files.createTempDirectory("rvport-edit-outside-");
        try {
            Files.createSymbolicLink(root.resolve("link"),outside);
            code("SOURCE_REQUEST_INVALID",()->service.apply(root,List.of(create("link/escape","x"))));
            code("SOURCE_REQUEST_INVALID",()->service.apply(root.resolve("link"),List.of(create("x","x"))));
            assertThat(Files.list(outside).toList()).isEmpty();
        } finally { Files.delete(outside); }
        assertThat(Files.readString(root.resolve("exists"))).isEqualTo("old");assertThat(root.resolve("a")).doesNotExist();
    }
    @Test void enforcesUtf8TextFileCountAndTotalBudgets() throws Exception {
        code("SOURCE_OBJECT_UNSUPPORTED",()->service.apply(root,List.of(create("zero","a\0b"))));
        Path binary=Files.write(root.resolve("binary"),new byte[]{(byte)0xff});
        code("SOURCE_OBJECT_UNSUPPORTED",()->service.apply(root,List.of(update("binary","new",hash(binary)))));
        var tooMany=new ArrayList<SourceManualEdits.Edit>();for(int i=0;i<101;i++)tooMany.add(create("f"+i,"x"));
        code("SOURCE_PAYLOAD_TOO_LARGE",()->service.apply(root,tooMany));
        code("SOURCE_PAYLOAD_TOO_LARGE",()->service.apply(root,List.of(create("big","x".repeat(SourceManualEdits.MAX_FILE_BYTES+1)))));
        code("SOURCE_PAYLOAD_TOO_LARGE",()->service.apply(root,List.of(create("wide","中".repeat(SourceManualEdits.MAX_FILE_BYTES/2)))));
        var total=new ArrayList<SourceManualEdits.Edit>();for(int i=0;i<5;i++)total.add(create("f"+i,"x".repeat(SourceManualEdits.MAX_FILE_BYTES)));
        code("SOURCE_PAYLOAD_TOO_LARGE",()->service.apply(root,total));
        assertThat(root.resolve("f0")).doesNotExist();
        Path huge=Files.write(root.resolve("huge"),new byte[SourceManualEdits.MAX_FILE_BYTES+1]);
        code("SOURCE_PAYLOAD_TOO_LARGE",()->service.apply(root,List.of(update("huge","new",hash(huge)))));
    }
    private String hash(Path path) throws Exception { return SourceSelection.hash(Files.readAllBytes(path)); }
    private SourceManualEdits.Edit create(String path,String content) { return new SourceManualEdits.Edit(SourceManualEdits.Action.UPSERT,path,content,null,true); }
    private SourceManualEdits.Edit update(String path,String content,String hash) { return new SourceManualEdits.Edit(SourceManualEdits.Action.UPSERT,path,content,hash,false); }
    private void code(String code,org.assertj.core.api.ThrowableAssert.ThrowingCallable operation) {
        assertThatThrownBy(operation).isInstanceOfSatisfying(ApiException.class,ex->{assertThat(ex.code()).isEqualTo(code);assertThat(ex.details()).containsKey("messageEn");});
    }
}
