package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.common.web.PageResponse;
import cn.rvport.backend.project.ProjectAccessService;
import cn.rvport.backend.report.review.SourceSelection;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.Path;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** 仅读取本项目已登记提交的 Git blob；不读可变工作目录、候选目录或用户 revision 表达式。 */
@Service
public class SourceCommitFiles {
    private static final int MAX_TEXT_BYTES=10*1024*1024;
    private final ProjectAccessService access;
    private final SourceWorkspaceRepository workspaces;
    private final ManagedSourceGit git;
    public SourceCommitFiles(ProjectAccessService access,SourceWorkspaceRepository workspaces,ManagedSourceGit git) {
        this.access=access;this.workspaces=workspaces;this.git=git;
    }
    record Snapshot(UUID project,String commit,UUID revision,Path repository,List<ManagedSourceGit.Entry> entries) { }
    Snapshot snapshot(UUID project,String commit,UUID actor,boolean admin) {
        access.requireProjectAccess(project,actor,admin);SourceWorkspace.requireCommit(commit);
        var registered=workspaces.commit(project,commit).orElseThrow(SourceCommitFiles::missing);
        var workspace=workspaces.find(project).orElseThrow(SourceCommitFiles::missing);Path repository=Path.of(workspace.repositoryPath());
        try {
            if(!registered.tree().equals(git.tree(repository,commit)))throw unavailable("SOURCE_CONTENT_CHANGED");
            return new Snapshot(project,commit,registered.revisionId(),repository,git.entries(repository,commit));
        } catch(IllegalStateException ex) {throw unavailable("SOURCE_CONTEXT_UNAVAILABLE");}
    }
    public PageResponse<Map<String,Object>> files(UUID project,String commit,UUID actor,boolean admin,String parentKey,String keyword,int page,int size) {
        if(page<1 || size<1 || size>500 || keyword!=null && keyword.length()>500)throw invalid();
        var snapshot=snapshot(project,commit,actor,admin);Map<String,Map<String,Object>> nodes=new TreeMap<>();
        for(var entry:snapshot.entries()) {
            String[] parts=entry.path().split("/");String parent="";
            for(int index=0;index<parts.length;index++) {
                String path=parent.isEmpty()?parts[index]:parent+"/"+parts[index];boolean directory=index<parts.length-1;
                if(!nodes.containsKey(path)) {
                    Map<String,Object> node=new LinkedHashMap<>();node.put("fileKey",key(project,commit,path,directory));node.put("path",path);node.put("name",parts[index]);
                    node.put("parentKey",parent.isEmpty()?null:key(project,commit,parent,true));node.put("kind",directory?"DIRECTORY":"FILE");
                    node.put("blobHash",directory?null:entry.blob());node.put("mode",directory?null:entry.mode());nodes.put(path,node);
                }
                parent=path;
            }
        }
        if(parentKey!=null && nodes.values().stream().noneMatch(node->parentKey.equals(node.get("fileKey")) && "DIRECTORY".equals(node.get("kind"))))throw missing();
        String search=keyword==null?"":keyword.trim().toLowerCase(Locale.ROOT);
        var rows=nodes.values().stream().filter(node->search.isEmpty()?Objects.equals(parentKey,node.get("parentKey")):
                node.get("path").toString().toLowerCase(Locale.ROOT).contains(search)).toList();
        return PageResponse.of(rows.stream().skip((long)(page-1)*size).limit(size).toList(),page,size,rows.size());
    }
    public Map<String,Object> context(UUID project,String commit,String fileKey,UUID actor,boolean admin,int start,int count) {
        if(start<1 || count<1 || count>500)throw invalid();
        var snapshot=snapshot(project,commit,actor,admin);
        var entry=snapshot.entries().stream().filter(file->key(project,commit,file.path(),false).equals(fileKey)).findFirst().orElseThrow(SourceCommitFiles::missing);
        byte[] bytes;
        try {bytes=git.blob(snapshot.repository(),entry.blob());}
        catch(IllegalStateException ex) {throw unavailable("SOURCE_CONTEXT_UNAVAILABLE");}
        Map<String,Object> result=new LinkedHashMap<>();result.put("commit",commit);result.put("sourceRevisionId",snapshot.revision());
        result.put("fileKey",fileKey);result.put("path",entry.path());result.put("blobHash",entry.blob());result.put("contentHash",SourceSelection.hash(bytes));
        if(bytes.length>MAX_TEXT_BYTES)return unavailable(result,"FILE_TOO_LARGE");
        String text;
        try {text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();}
        catch(CharacterCodingException ex) {return unavailable(result,"INVALID_UTF8");}
        if(text.indexOf('\0')>=0)return unavailable(result,"BINARY_FILE");
        String[] lines=text.isEmpty()?new String[0]:text.split("\\r\\n|\\r|\\n",-1);
        if(start>Math.max(1,lines.length))throw invalid();int end=(int)Math.min(lines.length,(long)start+count-1);
        List<Map<String,Object>> selected=new ArrayList<>();long responseBytes=0;
        for(int line=start;line<=end;line++) {
            responseBytes+=lines[line-1].getBytes(StandardCharsets.UTF_8).length;
            if(responseBytes>1024*1024)return unavailable(result,"SOURCE_CONTEXT_RESPONSE_TOO_LARGE");
            selected.add(Map.of("lineNumber",line,"text",lines[line-1]));
        }
        result.put("contextAvailable",true);result.put("startLine",start);result.put("endLine",end);result.put("totalLines",lines.length);result.put("lines",selected);
        result.put("hasMore",end<lines.length);return result;
    }
    static String key(UUID project,String commit,String path,boolean directory) {
        return (directory?"dir-":"file-")+SourceSelection.hash((project+"\n"+commit+"\n"+path).getBytes(StandardCharsets.UTF_8));
    }
    private Map<String,Object> unavailable(Map<String,Object> response,String reason) {
        response.put("contextAvailable",false);response.put("reasonCode",reason);response.put("lines",List.of());
        response.put("message","该文件无法作为在线文本展示，请根据原因检查文件类型或大小");
        response.put("messageEn","This file cannot be displayed as online text; check its type or size");return response;
    }
    private static ApiException invalid() {return new ApiException(HttpStatus.BAD_REQUEST,"SOURCE_REQUEST_INVALID","源码查询范围不正确",Map.of("messageEn","Invalid source query range"));}
    private static ApiException missing() {return new ApiException(HttpStatus.NOT_FOUND,"SOURCE_OBJECT_NOT_FOUND","源码提交或文件不存在",Map.of("messageEn","Source commit or file not found"));}
    private static ApiException unavailable(String code) {return new ApiException(HttpStatus.CONFLICT,code,"固定源码对象校验失败",Map.of("messageEn","Fixed source object verification failed"));}
}
