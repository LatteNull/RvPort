package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.report.review.SourceSelection;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** 明确提交对的只读 diff，供修复代码框使用；源码节点摘要不附带差异正文。 */
@Service
public class SourceCommitDiffService {
    private static final long MAX_FILE=2L*1024*1024,MAX_INSPECT=32L*1024*1024;
    private static final Pattern HUNK=Pattern.compile("^@@ -(\\d+)(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@.*$");
    private final SourceCommitFiles files;
    private final ManagedSourceGit git;
    public SourceCommitDiffService(SourceCommitFiles files,ManagedSourceGit git) {this.files=files;this.git=git;}
    record Change(String oldPath,String newPath,String oldBlobHash,String newBlobHash,String changeType) { }
    record Pair(SourceCommitFiles.Snapshot base,SourceCommitFiles.Snapshot target,List<Change> changes) { }
    public Map<String,Object> list(UUID project,String base,String target,UUID actor,boolean admin,String cursor,int limit) {
        if(limit<1 || limit>500)throw invalid();long deadline=System.nanoTime()+Duration.ofSeconds(30).toNanos();
        var pair=pair(project,base,target,actor,admin);String identity=identity(project,base,target,"files",limit);
        int offset=offset(cursor,identity);if(offset>pair.changes().size())throw invalid();
        var rows=new ArrayList<Map<String,Object>>();long[] budget={0};
        int end=(int)Math.min((long)offset+limit,pair.changes().size());
        for(int i=offset;i<end;i++) {
            var change=pair.changes().get(i);var row=summary(project,base,target,change);
            row.putAll(availability(pair,change,deadline,budget));rows.add(row);
        }
        var result=new LinkedHashMap<String,Object>();result.put("baseCommit",base);result.put("targetCommit",target);result.put("items",rows);
        result.put("total",pair.changes().size());result.put("nextCursor",end<pair.changes().size()?cursor(identity,end):null);result.put("truncated",false);return result;
    }
    public Map<String,Object> hunks(UUID project,String base,String target,String key,UUID actor,boolean admin,String cursor,int limit) {
        if(limit<1 || limit>2000)throw invalid();long deadline=System.nanoTime()+Duration.ofSeconds(30).toNanos();
        var pair=pair(project,base,target,actor,admin);var change=pair.changes().stream().filter(value->key(project,base,target,value).equals(key)).findFirst()
                .orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"SOURCE_OBJECT_NOT_FOUND","差异文件不存在",Map.of("messageEn","Diff file not found")));
        String identity=identity(project,base,target,key,limit);int offset=offset(cursor,identity);
        var result=summary(project,base,target,change);result.putAll(availability(pair,change,deadline,new long[]{0}));
        result.put("lines",List.of());result.put("nextCursor",null);result.put("truncated",false);
        if(!Boolean.TRUE.equals(result.get("contentAvailable")))return result;
        String diff;
        try {
            var paths=new LinkedHashSet<String>();if(change.oldPath()!=null)paths.add(change.oldPath());if(change.newPath()!=null)paths.add(change.newPath());
            diff=git.diff(pair.base().repository(),base,target,List.copyOf(paths),Duration.ofNanos(Math.max(1,deadline-System.nanoTime())));
        } catch(IllegalStateException ex) {result.putAll(unavailable("SOURCE_DIFF_UNAVAILABLE",false));return result;}
        if(System.nanoTime()>deadline) {result.putAll(unavailable("SOURCE_DIFF_BUDGET_EXCEEDED",false));return result;}
        var lines=parse(diff);if(offset>lines.size())throw invalid();var selected=new ArrayList<Map<String,Object>>();int end=offset;long bytes=0;
        while(end<lines.size() && selected.size()<limit) {
            var line=lines.get(end);long size=line.get("text").toString().getBytes(StandardCharsets.UTF_8).length+128L;
            if(bytes+size>1024*1024)break;bytes+=size;selected.add(line);end++;
        }
        if(end==offset && end<lines.size()) {result.putAll(unavailable("SOURCE_DIFF_LINE_TOO_LARGE",false));return result;}
        result.put("lines",selected);result.put("nextCursor",end<lines.size()?cursor(identity,end):null);result.put("truncated",end<lines.size());
        result.put("reasonCode",end<lines.size()?"SOURCE_DIFF_PAGE_LIMIT":null);result.put("totalLines",lines.size());return result;
    }
    private Pair pair(UUID project,String base,String target,UUID actor,boolean admin) {
        var left=files.snapshot(project,base,actor,admin);var right=files.snapshot(project,target,actor,admin);
        if(!left.repository().equals(right.repository()))throw SourceWorkspace.conflict("SOURCE_WORKSPACE_RECOVERY_REQUIRED");
        var old=new TreeMap<String,ManagedSourceGit.Entry>();var next=new TreeMap<String,ManagedSourceGit.Entry>();
        left.entries().forEach(value->old.put(value.path(),value));right.entries().forEach(value->next.put(value.path(),value));
        var changes=new ArrayList<Change>();
        for(String path:new ArrayList<>(old.keySet()))if(next.containsKey(path)) {
            var a=old.remove(path);var b=next.remove(path);
            if(!a.blob().equals(b.blob()) || !a.mode().equals(b.mode()))changes.add(new Change(path,path,a.blob(),b.blob(),"MODIFIED"));
        }
        // 精确 blob 的重命名按路径排序一对一匹配；不猜测相似度。
        var byBlob=new HashMap<String,ArrayDeque<ManagedSourceGit.Entry>>();
        next.values().forEach(value->byBlob.computeIfAbsent(value.blob(),ignored->new ArrayDeque<>()).add(value));
        for(var a:old.values()) {
            var candidates=byBlob.get(a.blob());
            var match=candidates==null?null:candidates.pollFirst();
            if(match==null)changes.add(new Change(a.path(),null,a.blob(),null,"DELETED"));
            else {changes.add(new Change(a.path(),match.path(),a.blob(),match.blob(),"RENAMED"));next.remove(match.path());}
        }
        next.values().forEach(value->changes.add(new Change(null,value.path(),null,value.blob(),"ADDED")));
        changes.sort(Comparator.comparing(value->Objects.toString(value.newPath(),value.oldPath())));
        return new Pair(left,right,List.copyOf(changes));
    }
    private Map<String,Object> availability(Pair pair,Change change,long deadline,long[] budget) {
        try {
            for(String blob:new LinkedHashSet<>(Arrays.asList(change.oldBlobHash(),change.newBlobHash()))) {
                if(blob==null)continue;
                if(System.nanoTime()>deadline)return unavailable("SOURCE_DIFF_BUDGET_EXCEEDED",false);
                long size=git.blobSize(pair.base().repository(),blob);
                if(size>MAX_FILE)return unavailable("SOURCE_DIFF_FILE_TOO_LARGE",false);
                if(size<0 || budget[0]+size>MAX_INSPECT)return unavailable("SOURCE_DIFF_BUDGET_EXCEEDED",false);
                byte[] bytes=git.blob(pair.base().repository(),blob);budget[0]+=bytes.length;
                String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
                if(text.indexOf('\0')>=0)return unavailable("BINARY_FILE",true);
            }
            return Map.of("contentAvailable",true,"binary",false);
        } catch(CharacterCodingException ex) {return unavailable("INVALID_UTF8",false);}
        catch(IllegalStateException ex) {return unavailable("SOURCE_CONTEXT_UNAVAILABLE",false);}
    }
    static List<Map<String,Object>> parse(String diff) {
        var result=new ArrayList<Map<String,Object>>();int old=0,next=0,hunk=0;boolean active=false;
        for(String line:diff.split("\n",-1)) {
            var matcher=HUNK.matcher(line);
            if(matcher.matches()) {old=Integer.parseInt(matcher.group(1));next=Integer.parseInt(matcher.group(2));hunk++;active=true;continue;}
            if(line.startsWith("diff --git ")) {active=false;continue;}
            if(!active || line.isEmpty() || line.startsWith("\\"))continue;
            char type=line.charAt(0);if(type!=' ' && type!='+' && type!='-')continue;
            var row=new LinkedHashMap<String,Object>();row.put("hunk",hunk);row.put("kind",type=='+'?"ADDED":type=='-'?"DELETED":"CONTEXT");
            row.put("oldLine",type=='+'?null:old++);row.put("newLine",type=='-'?null:next++);row.put("text",line.substring(1));result.add(row);
        }
        return List.copyOf(result);
    }
    private Map<String,Object> summary(UUID project,String base,String target,Change change) {
        var row=new LinkedHashMap<String,Object>();row.put("baseCommit",base);row.put("targetCommit",target);row.put("diffFileKey",key(project,base,target,change));
        row.put("oldPath",change.oldPath());row.put("newPath",change.newPath());row.put("oldBlobHash",change.oldBlobHash());row.put("newBlobHash",change.newBlobHash());row.put("changeType",change.changeType());return row;
    }
    private Map<String,Object> unavailable(String reason,boolean binary) {return Map.of("contentAvailable",false,"binary",binary,"reasonCode",reason,
            "message","差异正文不可用，请检查文件类型、对象或资源限制","messageEn","Diff content is unavailable; check file type, objects or resource limits");}
    private String key(UUID project,String base,String target,Change change) {return identity(project,base,target,change.oldPath()+"\n"+change.newPath(),0);}
    private String identity(UUID project,String base,String target,String extra,int limit) {return SourceSelection.hash((project+"\n"+base+"\n"+target+"\n"+extra+"\n"+limit).getBytes(StandardCharsets.UTF_8));}
    private String cursor(String identity,int offset) {return Base64.getUrlEncoder().withoutPadding().encodeToString((identity+":"+offset).getBytes(StandardCharsets.UTF_8));}
    private int offset(String cursor,String identity) {
        if(cursor==null)return 0;
        try {if(cursor.length()>256)throw invalid();var parts=new String(Base64.getUrlDecoder().decode(cursor),StandardCharsets.UTF_8).split(":",-1);
            if(parts.length!=2 || !parts[0].equals(identity))throw invalid();int offset=Integer.parseInt(parts[1]);if(offset<0)throw invalid();return offset;
        } catch(IllegalArgumentException ex) {throw invalid();}
    }
    private ApiException invalid() {return new ApiException(HttpStatus.BAD_REQUEST,"SOURCE_REQUEST_INVALID","差异分页参数不正确",Map.of("messageEn","Invalid diff pagination parameters"));}
}
