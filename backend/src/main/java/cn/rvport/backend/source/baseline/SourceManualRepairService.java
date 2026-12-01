package cn.rvport.backend.source.baseline;

import cn.rvport.backend.project.ProjectAccessService;
import cn.rvport.backend.report.review.CurrentFixListResolver;
import cn.rvport.backend.report.review.SourceSelection;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.jooq.JSONB;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 人工编辑入口：服务端确定操作者，幂等身份先登记，文件始终写在独立候选目录。 */
@Service
public class SourceManualRepairService {
    private final ProjectAccessService access;
    private final CurrentFixListResolver fixLists;
    private final SourceWorkspaceRepository workspaces;
    private final SourceRepairRepository sessions;
    private final SourceOperationRepository receipts;
    private final SourcePublicationRepository operations;
    private final SourceLeaseService leases;
    private final SourcePublicationService publications;
    private final SourceManualEdits edits;
    private final ManagedSourceGit git;
    private final ObjectMapper mapper;
    private final TransactionTemplate transaction;

    public SourceManualRepairService(ProjectAccessService access,CurrentFixListResolver fixLists,SourceWorkspaceRepository workspaces,
            SourceRepairRepository sessions,SourceOperationRepository receipts,SourcePublicationRepository operations,SourceLeaseService leases,
            SourcePublicationService publications,SourceManualEdits edits,ManagedSourceGit git,ObjectMapper mapper,PlatformTransactionManager manager) {
        this.access=access;this.fixLists=fixLists;this.workspaces=workspaces;this.sessions=sessions;this.receipts=receipts;this.operations=operations;
        this.leases=leases;this.publications=publications;this.edits=edits;this.git=git;this.mapper=mapper;this.transaction=new TransactionTemplate(manager);
    }

    public record Begin(String expectedHeadCommit,long expectedWorkspaceVersion,UUID confirmationId) { }
    public record Save(String expectedHeadCommit,long expectedWorkspaceVersion,String summary,String summaryEn,List<SourceManualEdits.Edit> operations) { }

    public Map<String,Object> begin(UUID project,UUID actor,boolean admin,String key,Begin request) throws IOException {
        access.requireProjectAccess(project,actor,admin);SourceOperationRepository.validateKey(key);String hash=hash(request);
        var response=transaction.execute(status->{
            workspaces.lockProject(project);
            var prior=receipts.replay(project,actor,"MANUAL_BEGIN",key,hash);if(prior!=null)return prior;
            if(request.confirmationId()!=null)fixLists.require(project,request.confirmationId());
            var session=leases.claimManual(project,actor,request.expectedHeadCommit(),request.expectedWorkspaceVersion(),json(request));
            Map<String,Object> result=Map.of("sessionId",session.id().toString(),"baseCommit",session.expectedHead(),
                    "workspaceVersion",session.expectedVersion(),"expiresAt",session.expiresAt().toString());
            receipts.remember(project,actor,"MANUAL_BEGIN",key,hash,result);return result;
        });
        var session=owned(project,actor,UUID.fromString((String)response.get("sessionId")));
        if(session.status()==SourceRepairSession.Status.ACTIVE)leases.prepareManual(session);
        return response;
    }

    public Map<String,Object> save(UUID project,UUID actor,boolean admin,UUID sessionId,String key,Save request) throws IOException {
        access.requireProjectAccess(project,actor,admin);SourceOperationRepository.validateKey(key);
        var session=owned(project,actor,sessionId);expected(session,request.expectedHeadCommit(),request.expectedWorkspaceVersion());
        String hash=hash(request);
        var prior=operations.find(project,sessionId,key).orElse(null);
        if(prior!=null) {
            if(!hash.equals(prior.requestHash()))throw SourceWorkspace.conflict("SOURCE_IDEMPOTENCY_CONFLICT");
            // 已登记结果由发布协议恢复，不重复应用文件操作。
            if(prior.state()!=SourcePublicationRepository.State.PREPARING)
                return publications.publish(session,null,Path.of(session.candidatePath()),key,hash,request.summary(),english(request));
            throw SourceWorkspace.conflict("SOURCE_PUBLICATION_IN_PROGRESS");
        }
        leases.requireActive(session);
        var workspace=workspaces.find(project).orElseThrow(()->SourceWorkspace.conflict("SOURCE_WORKSPACE_UNINITIALIZED"));
        Path candidate=Path.of(session.candidatePath()).getParent().resolve("save-"+UUID.randomUUID());
        // 每次保存从 expectedHead 精确物化，不复用上次失败后可能已修改的候选。
        try {
            git.materialize(Path.of(workspace.repositoryPath()),session.expectedHead(),candidate);
            edits.apply(candidate,request.operations());
            return publications.publish(session,null,candidate,key,hash,request.summary(),english(request));
        } finally { SourcePrivateFiles.remove(candidate); }
    }

    public Map<String,Object> abort(UUID project,UUID actor,boolean admin,UUID sessionId,String key) {
        access.requireProjectAccess(project,actor,admin);SourceOperationRepository.validateKey(key);
        return transaction.execute(status->{
            workspaces.lockProject(project);var session=owned(project,actor,sessionId);
            String hash=sessionId.toString();var prior=receipts.replay(project,actor,"MANUAL_ABORT",key,hash);if(prior!=null)return prior;
            leases.abort(session,null);Map<String,Object> response=Map.of("sessionId",sessionId.toString(),"status","ABORTED");
            receipts.remember(project,actor,"MANUAL_ABORT",key,hash,response);return response;
        });
    }

    private SourceRepairSession owned(UUID project,UUID actor,UUID id) {
        var session=sessions.find(project,id).orElseThrow(()->SourceWorkspace.conflict("SOURCE_REPAIR_LEASE_LOST"));
        session.requireOwner(project,actor,null,null);
        if(session.kind()!=SourceRepairSession.Kind.MANUAL_REPAIR)throw SourceWorkspace.conflict("SOURCE_REPAIR_LEASE_LOST");
        return session;
    }
    private void expected(SourceRepairSession session,String head,long version) {
        if(!session.expectedHead().equals(head) || session.expectedVersion()!=version)throw SourceWorkspace.conflict("SOURCE_WORKSPACE_CHANGED");
    }
    private String english(Save request) { return request.summaryEn()==null?"Manual source repair":request.summaryEn(); }
    private String hash(Object request) {
        try { return SourceSelection.hash(mapper.writeValueAsBytes(request)); }
        catch(com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalArgumentException("SOURCE_REQUEST_INVALID",ex); }
    }
    private JSONB json(Object request) {
        try { return JSONB.valueOf(mapper.writeValueAsString(request)); }
        catch(com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalArgumentException("SOURCE_REQUEST_INVALID",ex); }
    }
}
