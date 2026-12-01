package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.project.ProjectAccessService;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SourceWorkspaceQueryService {
    private final ProjectAccessService access;
    private final SourceWorkspaceRepository workspaces;
    private final SourceRepairRepository sessions;
    public SourceWorkspaceQueryService(ProjectAccessService access,SourceWorkspaceRepository workspaces,SourceRepairRepository sessions) {
        this.access=access;this.workspaces=workspaces;this.sessions=sessions;
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> summary(UUID project,UUID actor,boolean admin) {
        access.requireProjectAccess(project,actor,admin);
        return facts(project,actor);
    }

    /** 内部聚合调用方负责项目授权；返回值不含 Git 仓库或候选目录。 */
    public Map<String,Object> facts(UUID project,UUID actor) {
        var workspace=workspaces.find(project).orElse(null);
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("state",workspace==null?"UNINITIALIZED":workspace.state().name());
        result.put("workspaceVersion",workspace==null?null:workspace.version());
        result.put("baselineGeneration",workspace==null?null:workspace.baselineGeneration());
        result.put("initialCommit",workspace==null?null:workspace.initialCommit());
        result.put("baselineCommit",workspace==null?null:workspace.baselineCommit());
        result.put("headCommit",workspace==null?null:workspace.headCommit());
        result.put("baselineRevisionId",workspace==null?null:workspace.baselineRevisionId());
        result.put("headRevisionId",workspace==null?null:workspace.headRevisionId());
        result.put("hasPendingBaseline",workspace!=null && workspace.hasPendingBaseline());
        result.put("pendingCommitCount",workspace==null?0L:workspaces.pendingCount(workspace));
        result.put("canConfirmBaseline",workspace!=null && workspace.canConfirm());
        result.put("canStartAnalysis",workspace!=null && workspace.canAnalyze());
        result.put("canGenerateReport",workspace!=null && workspace.canAnalyze());
        String code=workspace==null?"SOURCE_WORKSPACE_UNINITIALIZED":workspace.blocker();
        result.put("reasonCode",code);
        result.put("reason",code==null?null:SourceWorkspace.conflict(code).getMessage());
        result.put("reasonEn",code==null?null:SourceWorkspace.conflict(code).details().get("messageEn"));
        result.put("analysisChain",workspaces.currentChain(project).orElse(null));
        result.put("session",sessions.active(project).filter(session->session.actorId().equals(actor))
                .map(session->Map.<String,Object>of("sessionId",session.id(),"status",session.status(),"expiresAt",session.expiresAt())).orElse(null));
        return result;
    }

    public record CommitSummary(String commit,String parentCommit,UUID revisionId,long sequence,String origin,UUID actorId,UUID taskId,
            String summary,String summaryEn,java.time.OffsetDateTime createdAt,boolean isInitial,boolean isBaseline,boolean isHead) { }
    public record CommitPage(List<CommitSummary> items,String nextCursor,long snapshotSequence,long workspaceVersion,
            String initialCommit,String baselineCommit,String headCommit) { }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public CommitPage commits(UUID project,UUID actor,boolean admin,String cursor,int limit) {
        access.requireProjectAccess(project,actor,admin);
        if(limit<1 || limit>100) throw invalid();
        var workspace=workspaces.find(project).orElseThrow(()->SourceWorkspace.conflict("SOURCE_WORKSPACE_UNINITIALIZED"));
        String head=workspace.headCommit(),baseline=workspace.baselineCommit();long version=workspace.version(),snapshot,before;
        if(cursor==null) {
            snapshot=workspaces.commit(project,head).orElseThrow(()->SourceWorkspace.conflict("SOURCE_WORKSPACE_RECOVERY_REQUIRED")).sequence();
            before=Math.addExact(snapshot,1);
        } else {
            try {
                if(cursor.length()>1024) throw invalid();
                var parts=new String(Base64.getUrlDecoder().decode(cursor),StandardCharsets.UTF_8).split(":",-1);
                if(parts.length!=8 || !"2".equals(parts[0]) || !project.toString().equals(parts[1]) || Integer.parseInt(parts[6])!=limit) throw invalid();
                head=parts[2];SourceWorkspace.requireCommit(head);snapshot=Long.parseLong(parts[3]);before=Long.parseLong(parts[4]);version=Long.parseLong(parts[5]);
                baseline=parts[7];SourceWorkspace.requireCommit(baseline);
                if(snapshot<1 || before<1 || before>snapshot || version<1 || version>workspace.version()) throw invalid();
            } catch(IllegalArgumentException ex) { throw invalid(); }
            var anchor=workspaces.commit(project,head).orElseThrow(()->SourceWorkspace.conflict("SOURCE_WORKSPACE_CHANGED"));
            if(anchor.sequence()!=snapshot) throw invalid();
            var base=workspaces.commit(project,baseline).orElseThrow(SourceWorkspaceQueryService.this::invalid);
            if(base.sequence()>snapshot)throw invalid();
        }
        var rows=workspaces.commits(project,snapshot,before,limit);
        String next=rows.size()==limit && rows.getLast().sequence()>1
                ? Base64.getUrlEncoder().withoutPadding().encodeToString(("2:"+project+":"+head+":"+snapshot+":"+rows.getLast().sequence()+":"+version+":"+limit+":"+baseline).getBytes(StandardCharsets.UTF_8)):null;
        String fixedHead=head,fixedBaseline=baseline;
        var items=rows.stream().map(row->new CommitSummary(row.commit(),row.parentCommit(),row.revisionId(),row.sequence(),row.origin(),row.actorId(),row.taskId(),
                row.summary(),row.summaryEn(),row.createdAt(),workspace.initialCommit().equals(row.commit()),fixedBaseline.equals(row.commit()),fixedHead.equals(row.commit()))).toList();
        return new CommitPage(items,next,snapshot,version,workspace.initialCommit(),baseline,head);
    }

    private ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST,"SOURCE_REQUEST_INVALID","源码提交分页参数无效",Map.of("messageEn","Invalid source commit pagination"));
    }
}
