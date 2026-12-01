package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.kb.*;
import cn.rvport.backend.modelprofile.*;
import cn.rvport.backend.optimization.OptimizationCycleService;
import cn.rvport.backend.project.ProjectAccessService;
import cn.rvport.backend.report.review.SourceSelection;
import cn.rvport.backend.source.SourceRepository;
import cn.rvport.backend.task.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SourceBaselineConfirmationService {
    public enum Mode { NONE,KB_STANDARD,KB_AI_ENHANCED }
    public record ScanOptions(String ruleVersion,String language,String sourceArch,KbScanScope scanScope,List<String> excludePaths) { }
    public record Request(String expectedHeadCommit,String expectedBaselineCommit,long expectedWorkspaceVersion,Mode afterConfirm,ScanOptions scanOptions) { }
    private final ProjectAccessService access;
    private final SourceWorkspaceRepository workspaces;
    private final SourceBaselineConfirmationRepository confirmations;
    private final SourceRepository sources;
    private final KbScanService kb;
    private final ModelProfileService models;
    private final OptimizationCycleService cycles;
    private final SourceWorkspaceEvents sourceEvents;
    private final TaskEventService events;
    private final ObjectMapper mapper;
    private final TransactionTemplate transaction;
    public SourceBaselineConfirmationService(ProjectAccessService access,SourceWorkspaceRepository workspaces,SourceBaselineConfirmationRepository confirmations,
            SourceRepository sources,KbScanService kb,ModelProfileService models,OptimizationCycleService cycles,SourceWorkspaceEvents sourceEvents,
            TaskEventService events,ObjectMapper mapper,PlatformTransactionManager manager) {
        this.access=access;this.workspaces=workspaces;this.confirmations=confirmations;this.sources=sources;this.kb=kb;this.models=models;this.cycles=cycles;
        this.sourceEvents=sourceEvents;this.events=events;this.mapper=mapper;this.transaction=new TransactionTemplate(manager);
    }
    public Map<String,Object> confirm(UUID project,UUID actor,boolean admin,String key,Request request) {
        access.requireProjectAccess(project,actor,admin);SourceOperationRepository.validateKey(key);
        if(request==null || request.afterConfirm()==null || request.afterConfirm()==Mode.NONE && request.scanOptions()!=null)throw invalid();
        SourceWorkspace.requireCommit(request.expectedHeadCommit());SourceWorkspace.requireCommit(request.expectedBaselineCommit());
        if(request.expectedWorkspaceVersion()<1)throw invalid();
        String hash=hash(request);var prior=confirmations.replay(project,actor,key,hash);if(prior!=null)return prior;
        // 规则文件摘要在事务外计算；基线移动与持久参数/链登记仍在一个短事务内。
        var options=request.afterConfirm()==Mode.NONE?null:resolve(request.scanOptions());
        return transaction.execute(status->{
            workspaces.lockProject(project);var replay=confirmations.replay(project,actor,key,hash);if(replay!=null)return replay;
            var workspace=workspaces.find(project).orElseThrow(()->SourceWorkspace.conflict("SOURCE_WORKSPACE_UNINITIALIZED"));
            workspace.requireConfirmation(request.expectedHeadCommit(),request.expectedBaselineCommit(),request.expectedWorkspaceVersion());
            var revision=sources.findById(workspace.headRevisionId()).orElseThrow(()->SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED"));
            if(!project.equals(revision.projectId()) || !workspace.headCommit().equals(revision.gitCommit()))throw SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED");
            ModelExecutionSelection model=request.afterConfirm()==Mode.KB_AI_ENHANCED?model(actor):null;
            UUID confirmation=UUID.randomUUID(),chain=request.afterConfirm()==Mode.NONE?null:UUID.randomUUID();
            var updated=new SourceWorkspace(project,workspace.originType(),workspace.initialCommit(),workspace.headCommit(),workspace.headCommit(),
                    workspace.headRevisionId(),workspace.headRevisionId(),SourceWorkspace.State.READY,Math.addExact(workspace.version(),1),
                    Math.addExact(workspace.baselineGeneration(),1),workspace.leaseGeneration(),workspace.repositoryPath());
            Map<String,Object> input=new LinkedHashMap<>();input.put("sourceBaseline",SourceBaselineEligibility.identity(updated));
            input.put("configurationUserId",actor);input.put("afterConfirm",request.afterConfirm());input.put("scanOptions",options);input.put("modelExecution",model);
            Map<String,Object> result=new LinkedHashMap<>();result.put("confirmationId",confirmation);result.put("chainId",chain);result.put("actorId",actor);
            result.put("previousBaselineCommit",workspace.baselineCommit());result.put("baselineCommit",updated.baselineCommit());
            result.put("previousSourceRevisionId",workspace.baselineRevisionId());result.put("sourceRevisionId",updated.baselineRevisionId());
            result.put("baselineGeneration",updated.baselineGeneration());result.put("workspaceVersion",updated.version());result.put("state","READY");
            result.put("afterConfirm",request.afterConfirm());result.put("scanOptions",options);
            result.put("workspace",Map.of("initialCommit",updated.initialCommit(),"baselineCommit",updated.baselineCommit(),"headCommit",updated.headCommit(),
                    "baselineRevisionId",updated.baselineRevisionId(),"headRevisionId",updated.headRevisionId(),"state","READY","workspaceVersion",updated.version(),"baselineGeneration",updated.baselineGeneration()));
            confirmations.create(confirmation,workspace,actor,key,hash,request.afterConfirm().name(),input,result);
            if(chain!=null)confirmations.createChain(chain,project,confirmation,actor,input,confirmations.reportGuard(project));
            if(!workspaces.confirm(workspace))throw SourceWorkspace.conflict("SOURCE_WORKSPACE_CHANGED");
            sources.clearActive(project);if(sources.activate(project,updated.baselineRevisionId())==null)throw SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED");
            cycles.createOrReuseActiveCycle(project,updated.baselineRevisionId());sourceEvents.baseline(updated,workspace.baselineCommit(),confirmation,chain);
            events.appendProjectContextChanged(project,"context",TaskEventResource.of("source_revision",updated.baselineRevisionId()),
                    List.of("activeSourceRevision","sourceWorkspace","readiness"),"源码分析基线已确认");
            return result;
        });
    }
    private KbScanService.ResolvedOptions resolve(ScanOptions options) {
        try {return kb.resolveOptions(options==null?null:new KbScanRequest(null,options.ruleVersion(),options.language(),options.sourceArch(),options.scanScope(),options.excludePaths()));}
        catch(IllegalArgumentException ex) {throw invalid();}
    }
    private ModelExecutionSelection model(UUID actor) {
        var config=models.resolveAgentForStage(ModelProfileStage.REPORT_AI_REVIEW,actor);
        if(config==null || config.model()==null || !config.model().enabled() || blank(config.model().model()) || blank(config.model().baseUrl()) || blank(config.model().apiKey())
                || config.runtime()==null || blank(config.runtime().getExecutablePath()))throw new ApiException(HttpStatus.CONFLICT,"REPORT_AI_MODEL_NOT_CONFIGURED",
                        "请配置个人报告复核 Agent 和模型",Map.of("messageEn","Configure your personal report review agent and model"));
        return ModelExecutionSelection.from(actor,config);
    }
    private boolean blank(String value) {return value==null || value.isBlank();}
    private String hash(Request request) {
        try {return SourceSelection.hash(mapper.writeValueAsBytes(request));}
        catch(java.io.IOException ex) {throw invalid();}
    }
    private ApiException invalid() {return new ApiException(HttpStatus.BAD_REQUEST,"SOURCE_REQUEST_INVALID","基线确认参数不正确",Map.of("messageEn","Invalid baseline confirmation parameters"));}
}
