package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.report.review.SourceSelection;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** 只在平台新建的独立候选目录上应用；验证全部操作后才写入，发布由外层原子提交完成。 */
@Component
public class SourceManualEdits {
    static final int MAX_FILES=100,MAX_FILE_BYTES=2*1024*1024,MAX_TOTAL_BYTES=8*1024*1024;
    public enum Action { UPSERT, DELETE }
    public record Edit(Action action,String path,String content,String expectedContentHash,boolean expectedAbsent) { }
    private record Validated(Edit edit,Path file,byte[] content) { }

    public void apply(Path candidate,List<Edit> edits) throws IOException {
        if(edits==null || edits.isEmpty()) throw invalid();
        if(edits.size()>MAX_FILES) throw tooLarge();
        if(Files.isSymbolicLink(candidate) || !Files.isDirectory(candidate,LinkOption.NOFOLLOW_LINKS)) throw invalid();
        List<Validated> validated=new ArrayList<>();Set<String> paths=new HashSet<>();long total=0;
        for(Edit edit:edits) {
            if(edit==null || edit.action()==null) throw invalid();
            ManagedSourceGit.requirePath(edit.path());
            if(!paths.add(edit.path())) throw invalid();
            Path file=candidate.resolve(edit.path()).normalize();
            if(!file.startsWith(candidate.normalize())) throw invalid();
            rejectLinks(candidate,file);
            boolean exists=Files.exists(file,LinkOption.NOFOLLOW_LINKS);
            if(exists && !Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)) throw invalid();
            if(edit.expectedAbsent()) {
                if(edit.expectedContentHash()!=null || edit.action()!=Action.UPSERT) throw invalid();
                if(exists) throw changed();
            } else {
                if(edit.expectedContentHash()==null || !edit.expectedContentHash().matches("[0-9a-f]{64}")) throw invalid();
                if(!exists) throw changed();
                if(Files.size(file)>MAX_FILE_BYTES) throw tooLarge();
                byte[] previous=Files.readAllBytes(file);requireText(previous);
                if(!SourceSelection.hash(previous).equals(edit.expectedContentHash())) throw changed();
            }
            byte[] content=null;
            if(edit.action()==Action.UPSERT) {
                if(edit.content()==null) throw invalid();
                if(edit.content().length()>MAX_FILE_BYTES) throw tooLarge();
                try {
                    ByteBuffer encoded=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(edit.content()));
                    content=new byte[encoded.remaining()];encoded.get(content);
                } catch(java.nio.charset.CharacterCodingException ex) { throw invalid(); }
                requireText(content);total+=content.length;
                if(content.length>MAX_FILE_BYTES || total>MAX_TOTAL_BYTES) throw tooLarge();
            } else if(edit.content()!=null) throw invalid();
            validated.add(new Validated(edit,file,content));
        }
        // 同一次请求不接受父文件与其子路径，避免操作顺序改变结果。
        for(String path:paths) {
            int slash=path.indexOf('/');
            while(slash>=0) {
                if(paths.contains(path.substring(0,slash))) throw invalid();
                slash=path.indexOf('/',slash+1);
            }
        }
        for(var operation:validated) {
            if(operation.edit().action()==Action.DELETE) Files.delete(operation.file());
            else {
                Files.createDirectories(operation.file().getParent());
                Files.write(operation.file(),operation.content(),StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING,
                        StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
            }
        }
    }

    private void rejectLinks(Path root,Path file) {
        Path current=root;
        for(Path part:root.relativize(file)) {
            current=current.resolve(part);
            if(Files.isSymbolicLink(current)) throw invalid();
            if(!current.equals(file) && Files.exists(current,LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(current,LinkOption.NOFOLLOW_LINKS)) throw invalid();
        }
    }
    private void requireText(byte[] content) {
        for(byte value:content) if(value==0) throw unsupported();
        try { StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(content)); }
        catch(java.nio.charset.CharacterCodingException ex) { throw unsupported(); }
    }
    private ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST,"SOURCE_REQUEST_INVALID","源码修改请求无效",Map.of("messageEn","Invalid source edit request"));
    }
    private ApiException changed() {
        return new ApiException(HttpStatus.CONFLICT,"SOURCE_CONTENT_CHANGED","文件内容已变化，请重新读取",Map.of("messageEn","File content changed; reload the source"));
    }
    private ApiException unsupported() {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,"SOURCE_OBJECT_UNSUPPORTED","在线编辑仅支持 UTF-8 文本",Map.of("messageEn","Online editing supports UTF-8 text only"));
    }
    private ApiException tooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,"SOURCE_PAYLOAD_TOO_LARGE","源码修改超过大小限制",Map.of("messageEn","Source edits exceed the size limit"));
    }
}
