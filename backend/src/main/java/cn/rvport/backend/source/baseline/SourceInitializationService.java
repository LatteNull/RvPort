package cn.rvport.backend.source.baseline;

import cn.rvport.backend.config.RvPortProperties;
import cn.rvport.backend.optimization.OptimizationCycleService;
import cn.rvport.backend.project.ProjectAccessService;
import cn.rvport.backend.report.review.ReportSourceMaterializer;
import cn.rvport.backend.source.*;
import cn.rvport.backend.task.TaskEventResource;
import cn.rvport.backend.task.TaskEventService;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 已有项目显式初始化：保留旧 revision，新身份指向受管 Git 精确对象。 */
@Service
public class SourceInitializationService {
    private final ProjectAccessService access;
    private final SourceRepository sources;
    private final SourceWorkspaceRepository workspaces;
    private final SourceOperationRepository operations;
    private final ReportSourceMaterializer materializer;
    private final ManagedSourceGit git;
    private final RvPortProperties properties;
    private final OptimizationCycleService cycles;
    private final TaskEventService events;
    private final TransactionTemplate transaction;
    public SourceInitializationService(ProjectAccessService access,SourceRepository sources,SourceWorkspaceRepository workspaces,
            SourceOperationRepository operations,ReportSourceMaterializer materializer,ManagedSourceGit git,RvPortProperties properties,
            OptimizationCycleService cycles,TaskEventService events,PlatformTransactionManager manager) {
        this.access=access;this.sources=sources;this.workspaces=workspaces;this.operations=operations;this.materializer=materializer;
        this.git=git;this.properties=properties;this.cycles=cycles;this.events=events;this.transaction=new TransactionTemplate(manager);
    }

    public Map<String,Object> initialize(UUID project,UUID expectedRevision,String key,UUID actor,boolean admin) throws IOException,InterruptedException {
        access.requireProjectAccess(project,actor,admin);SourceOperationRepository.validateKey(key);
        if(expectedRevision==null) throw SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED");
        String hash=expectedRevision.toString();
        var prior=operations.replay(project,actor,"INITIALIZE",key,hash);
        if(prior!=null) { finishRef(project);return prior; }
        SourceRevisionView origin=current(project,expectedRevision);
        UUID revisionId=UUID.randomUUID();Path root=root(project).resolve(UUID.randomUUID().toString());
        Path repository=root.resolve("repository.git"),snapshot=root.resolve("revisions").resolve(revisionId.toString());
        git.initialize(repository);
        ManagedSourceGit.Prepared prepared;
        if(origin.revisionType()==SourceRevisionType.GIT) {
            if(origin.workingCopyPath()==null) throw new IOException("SOURCE_COMMIT_UNAVAILABLE");
            prepared=git.importCommit(repository,Path.of(origin.workingCopyPath()),origin.gitCommit(),null);
        } else try(var source=materializer.prepare(origin)) { prepared=git.prepare(repository,source.sourceRoot(),null,"Initial source baseline"); }
        Files.createDirectories(snapshot.getParent());git.materialize(repository,prepared.commit(),snapshot);
        var result=transaction.execute(status->{
            workspaces.lockProject(project);
            var replay=operations.replay(project,actor,"INITIALIZE",key,hash);if(replay!=null)return replay;
            current(project,expectedRevision);
            sources.clearActive(project);
            var revision=sources.createManaged(revisionId,origin,prepared.commit(),snapshot.toString(),"受管理源码基线 / Managed source baseline",true,actor);
            var workspace=new SourceWorkspace(project,origin.revisionType().name(),prepared.commit(),prepared.commit(),prepared.commit(),revision.id(),revision.id(),
                    SourceWorkspace.State.READY,1,1,0,repository.toString());
            workspaces.initialize(workspace,prepared.tree(),actor,"初始源码基线","Initial source baseline");
            new SourceWorkspaceEvents(events).baseline(workspace,null,null,null);
            cycles.createOrReuseActiveCycle(project,revision.id());
            events.appendProjectContextChanged(project,"context",TaskEventResource.of("source_revision",revision.id()),
                    List.of("activeSourceRevision","sourceWorkspace"),"源码基线已初始化");
            Map<String,Object> response=Map.of("sourceRevisionId",revision.id().toString(),"initialCommit",prepared.commit(),"baselineCommit",prepared.commit(),
                    "headCommit",prepared.commit(),"workspaceVersion",1L,"baselineGeneration",1L,"state","READY");
            operations.remember(project,actor,"INITIALIZE",key,hash,response);return response;
        });
        // 读取以 DB 登记 SHA 为准；ref 只是可恢复索引，不用于推断基线。
        finishRef(project);
        return result;
    }
    private void finishRef(UUID project) {
        var workspace=workspaces.find(project).orElseThrow(()->SourceWorkspace.conflict("SOURCE_WORKSPACE_RECOVERY_REQUIRED"));
        // 已完成初始化后正在修复的重放不干涉写会话。
        if(workspace.state()==SourceWorkspace.State.EDITING)return;
        if(workspace.leaseGeneration()!=0 || !workspace.headCommit().equals(workspace.initialCommit())) {
            if(workspace.state()==SourceWorkspace.State.RECOVERY_REQUIRED) throw SourceWorkspace.conflict("SOURCE_WORKSPACE_RECOVERY_REQUIRED");
            return;
        }
        try { git.alignHead(Path.of(workspace.repositoryPath()),workspace.headCommit()); }
        catch(RuntimeException failure) {
            transaction.executeWithoutResult(status->{
                workspaces.lockProject(project);
                var current=workspaces.find(project).orElseThrow(()->SourceWorkspace.conflict("SOURCE_WORKSPACE_RECOVERY_REQUIRED"));
                if(current.version()==workspace.version() && current.state()!=SourceWorkspace.State.RECOVERY_REQUIRED)
                    workspaces.changeState(current,SourceWorkspace.State.RECOVERY_REQUIRED);
            });
            throw SourceWorkspace.conflict("SOURCE_WORKSPACE_RECOVERY_REQUIRED");
        }
        if(workspace.state()==SourceWorkspace.State.RECOVERY_REQUIRED) transaction.executeWithoutResult(status->{
            workspaces.lockProject(project);
            var current=workspaces.find(project).orElseThrow(()->SourceWorkspace.conflict("SOURCE_WORKSPACE_RECOVERY_REQUIRED"));
            if(current.version()!=workspace.version()) throw SourceWorkspace.conflict("SOURCE_WORKSPACE_CHANGED");
            if(!workspaces.changeState(current,current.hasPendingBaseline()?SourceWorkspace.State.BASELINE_PENDING:SourceWorkspace.State.READY))
                throw SourceWorkspace.conflict("SOURCE_WORKSPACE_CHANGED");
        });
    }
    private SourceRevisionView current(UUID project,UUID expected) {
        if(workspaces.find(project).isPresent()) throw SourceWorkspace.conflict("SOURCE_WORKSPACE_CHANGED");
        var source=sources.findActive(project).orElseThrow(()->SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED"));
        if(!project.equals(source.projectId()) || !expected.equals(source.id())) throw SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED");
        return source;
    }
    private Path root(UUID project) {
        String configured=properties.runtime()==null?null:properties.runtime().sourceDir();
        return Path.of(configured==null || configured.isBlank()?"./runtime/sources":configured).toAbsolutePath().normalize()
                .resolve(project.toString()).resolve("managed");
    }
}
