package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.kb.*;
import cn.rvport.backend.modelprofile.ModelExecutionSelection;
import cn.rvport.backend.project.ProjectAccessService;
import cn.rvport.backend.report.ReportGenerateRequest;
import cn.rvport.backend.report.review.*;
import cn.rvport.backend.task.*;
import cn.rvport.backend.user.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.rvport.backend.source.baseline.SourceAnalysisChainRepository.State.*;

/** 每次仅推进一个持久步骤；创建任务与关联步骤使用同一数据库事务。 */
@Service
public class SourceAnalysisChainService {
    private final SourceAnalysisChainRepository chains;
    private final SourceBaselineConfirmationRepository confirmations;
    private final SourceWorkspaceRepository workspaces;
    private final SourceBaselineEligibility eligibility;
    private final SourceOperationRepository receipts;
    private final KbScanService kb;
    private final KbScanRepository kbRuns;
    private final TaskRepository tasks;
    private final ReportReviewGenerationService reports;
    private final ReportInputSelectionPolicy inputs;
    private final ReviewWorkspaceRepository reviews;
    private final ProjectAccessService access;
    private final UserRepository users;
    private final ObjectMapper mapper;
    private final TransactionTemplate transaction;
    public SourceAnalysisChainService(SourceAnalysisChainRepository chains,SourceBaselineConfirmationRepository confirmations,
            SourceWorkspaceRepository workspaces,SourceBaselineEligibility eligibility,SourceOperationRepository receipts,KbScanService kb,KbScanRepository kbRuns,
            TaskRepository tasks,ReportReviewGenerationService reports,ReportInputSelectionPolicy inputs,ReviewWorkspaceRepository reviews,
            ProjectAccessService access,UserRepository users,ObjectMapper mapper,PlatformTransactionManager manager) {
        this.chains=chains;this.confirmations=confirmations;this.workspaces=workspaces;this.eligibility=eligibility;this.receipts=receipts;this.kb=kb;
        this.kbRuns=kbRuns;this.tasks=tasks;this.reports=reports;this.inputs=inputs;this.reviews=reviews;this.access=access;this.users=users;this.mapper=mapper;
        this.transaction=new TransactionTemplate(manager);
    }
    public void advance(UUID project,UUID id) {
        var chain=require(project,id);
        if(Set.of(SUCCEEDED,FAILED,BLOCKED,SUPERSEDED).contains(chain.state()))return;
        try {
            boolean admin=actor(chain);eligibility.requireUnchanged(identity(chain));
            if(chain.state()==PENDING_REPORT) {createReport(chain,admin);return;}
            transaction.executeWithoutResult(status->{
                workspaces.lockProject(project);var current=require(project,id);
                if(current.version()!=chain.version())return;
                actor(current);eligibility.requireUnchanged(identity(current));
                if(current.state()==PENDING_KB) {
                    requireGuard(current);
                    var frozen=mapper.convertValue(current.input().get("scanOptions"),KbScanService.ResolvedOptions.class);
                    var request=new KbScanRequest(identity(current).sourceRevisionId(),frozen.ruleVersion(),String.join(",",frozen.identity().effectiveLanguages()),
                            frozen.identity().effectiveSourceArch(),mapper.convertValue(frozen.scanScope(),KbScanScope.class),frozen.excludePaths());
                    if(!frozen.equals(kb.resolveOptions(request)))throw SourceWorkspace.conflict("SOURCE_CHAIN_CONFIGURATION_CHANGED");
                    var task=kb.create(project,request,current.actorId(),admin,null);
                    var run=kbRuns.findByTaskId(task.id()).orElseThrow(()->SourceWorkspace.conflict("SOURCE_CHAIN_RESULT_UNAVAILABLE"));
                    chains.queued(current,"KB",task.id(),run.id(),current.reportGuard());return;
                }
                String step=current.state()==KB_RUNNING?"KB":"REPORT";
                var execution=step(current,step);var task=tasks.findById(execution.taskId()).orElseThrow(()->SourceWorkspace.conflict("SOURCE_CHAIN_RESULT_UNAVAILABLE"));
                if(task.status()==TaskStatus.PENDING || task.status()==TaskStatus.QUEUED || task.status()==TaskStatus.RUNNING)return;
                if(task.status()!=TaskStatus.SUCCEEDED) {
                    chains.finishStep(id,step,task.status()==TaskStatus.CANCELLED?"CANCELLED":"FAILED");
                    chains.transition(current,FAILED,"SOURCE_CHAIN_"+step+"_FAILED");return;
                }
                if("KB".equals(step)) {
                    requireGuard(current);var run=kbRuns.findById(execution.runId()).orElseThrow(()->SourceWorkspace.conflict("SOURCE_CHAIN_RESULT_UNAVAILABLE"));
                    if(run.status()!=TaskStatus.SUCCEEDED || !identity(current).sourceRevisionId().equals(run.sourceRevisionId()))
                        throw SourceWorkspace.conflict("SOURCE_CHAIN_RESULT_UNAVAILABLE");
                    chains.finishStep(id,step,"SUCCEEDED");chains.transition(current,PENDING_REPORT,null);
                } else {
                    var draft=reviews.draft(execution.runId()).orElseThrow(()->SourceWorkspace.conflict("SOURCE_CHAIN_RESULT_UNAVAILABLE"));
                    if(!"CURRENT".equals(draft.publishState()) || !identity(current).sourceRevisionId().equals(draft.sourceRevisionId()))
                        throw SourceWorkspace.conflict("SOURCE_CHAIN_SUPERSEDED");
                    chains.finishStep(id,step,"SUCCEEDED");chains.transition(current,SUCCEEDED,null);
                }
            });
        } catch(ApiException ex) {failIfUnchanged(chain,ex.code());}
    }
    private void createReport(SourceAnalysisChainRepository.Chain chain,boolean admin) {
        requireGuard(chain);var selection=inputs.current(chain.projectId());requireKb(chain,selection);
        var base=reviews.currentReport(chain.projectId()).flatMap(reviews::draft)
                .filter(draft->identity(chain).sourceRevisionId().equals(draft.sourceRevisionId())).orElse(null);
        var mode="KB_AI_ENHANCED".equals(String.valueOf(chain.input().get("afterConfirm")))?ReportMode.AI_ENHANCED:ReportMode.STANDARD;
        var request=new ReportGenerateRequest(identity(chain).sourceRevisionId(),mode,selection.contextHash(),base==null?null:base.reportId(),base==null?null:base.version());
        reports.create(chain.projectId(),request,"source-chain:"+chain.id()+":"+chain.version(),chain.actorId(),admin,new ReportReviewGenerationService.AutomaticGeneration() {
            public void validate(ReportInputSelectionPolicy.Selection selected,ModelExecutionSelection model) {
                var current=require(chain.projectId(),chain.id());
                if(current.version()!=chain.version() || current.state()!=PENDING_REPORT)throw SourceWorkspace.conflict("SOURCE_CHAIN_CHANGED");
                actor(current);eligibility.requireUnchanged(identity(current));requireGuard(current);requireKb(current,selected);
                var frozen=mapper.convertValue(current.input().get("modelExecution"),ModelExecutionSelection.class);
                if(!Objects.equals(frozen,model))throw SourceWorkspace.conflict("SOURCE_CHAIN_CONFIGURATION_CHANGED");
            }
            public ModelExecutionSelection modelSelection() {
                return mapper.convertValue(chain.input().get("modelExecution"),ModelExecutionSelection.class);
            }
            public void registered(UUID task,UUID report) {
                chains.queued(chain,"REPORT",task,report,confirmations.reportGuard(chain.projectId()));
            }
        });
    }
    private void requireKb(SourceAnalysisChainRepository.Chain chain,ReportInputSelectionPolicy.Selection selected) {
        var kb=step(chain,"KB");
        if(!identity(chain).sourceRevisionId().equals(selected.sourceRevisionId()) || selected.sources().stream()
                .noneMatch(source->"KB_FINDING".equals(source.type()) && kb.runId().equals(source.runId())))
            throw SourceWorkspace.conflict("SOURCE_CHAIN_RESULT_UNAVAILABLE");
    }
    public Map<String,Object> get(UUID project,UUID id,UUID actor,boolean admin) {
        access.requireProjectAccess(project,actor,admin);return response(require(project,id),actor);
    }
    public Map<String,Object> resume(UUID project,UUID id,UUID actor,boolean admin,long expectedVersion,String key) {
        access.requireProjectAccess(project,actor,admin);SourceOperationRepository.validateKey(key);
        return transaction.execute(status->{
            workspaces.lockProject(project);var chain=require(project,id);
            if(!chain.actorId().equals(actor))throw new ApiException(HttpStatus.FORBIDDEN,"SOURCE_CHAIN_ACTOR_REQUIRED","仅原确认者可以恢复任务链",
                    Map.of("messageEn","Only the original confirming user can resume this chain"));
            String hash=id+":"+expectedVersion;var prior=receipts.replay(project,actor,"CHAIN_RESUME",key,hash);if(prior!=null)return prior;
            if(chain.version()!=expectedVersion || chain.state()!=FAILED && chain.state()!=BLOCKED)throw SourceWorkspace.conflict("SOURCE_CHAIN_CHANGED");
            actor(chain);eligibility.requireUnchanged(identity(chain));requireGuard(chain);
            var steps=chains.steps(id);var kb=steps.stream().filter(value->"KB".equals(value.step())).findFirst().orElseThrow();
            var report=steps.stream().filter(value->"REPORT".equals(value.step())).findFirst().orElse(null);
            var next=kb.taskId()==null || Set.of("FAILED","CANCELLED").contains(kb.status())?PENDING_KB:
                    !"SUCCEEDED".equals(kb.status())?KB_RUNNING:report==null || Set.of("FAILED","CANCELLED").contains(report.status())?PENDING_REPORT:REPORT_RUNNING;
            chains.transition(chain,next,null);
            var result=response(require(project,id),actor);receipts.remember(project,actor,"CHAIN_RESUME",key,hash,result);return result;
        });
    }
    private void failIfUnchanged(SourceAnalysisChainRepository.Chain expected,String code) {
        transaction.executeWithoutResult(status->{workspaces.lockProject(expected.projectId());var current=require(expected.projectId(),expected.id());
            if(current.version()!=expected.version())return;
            var state=Set.of("SOURCE_INPUT_SUPERSEDED","SOURCE_BASELINE_PENDING","SOURCE_CHAIN_SUPERSEDED").contains(code)?SUPERSEDED:BLOCKED;
            chains.transition(current,state,code);
        });
    }
    public void requireGuard(SourceAnalysisChainRepository.Chain chain) {
        var current=confirmations.reportGuard(chain.projectId());
        if(!sameGuard(chain.reportGuard(),current))throw SourceWorkspace.conflict("SOURCE_CHAIN_SUPERSEDED");
    }
    static boolean sameGuard(Map<String,Object> left,Map<String,Object> right) {
        return left.keySet().equals(right.keySet()) && left.keySet().stream().allMatch(key->Objects.equals(
                Objects.toString(left.get(key),null),Objects.toString(right.get(key),null)));
    }
    private boolean actor(SourceAnalysisChainRepository.Chain chain) {
        var user=users.findById(chain.actorId()).filter(value->value.status()==UserStatus.ACTIVE && !value.mustChangePassword())
                .orElseThrow(()->SourceWorkspace.conflict("SOURCE_CHAIN_ACTOR_UNAVAILABLE"));
        access.requireProjectAccess(chain.projectId(),chain.actorId(),user.superAdmin());return user.superAdmin();
    }
    private SourceBaselineEligibility.Identity identity(SourceAnalysisChainRepository.Chain chain) {
        try {var identity=mapper.convertValue(chain.input().get("sourceBaseline"),SourceBaselineEligibility.Identity.class);
            if(identity==null || !chain.projectId().equals(identity.projectId()))throw SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED");return identity;
        } catch(IllegalArgumentException ex) {throw SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED");}
    }
    private SourceAnalysisChainRepository.Step step(SourceAnalysisChainRepository.Chain chain,String type) {
        return chains.steps(chain.id()).stream().filter(value->type.equals(value.step())).findFirst().orElseThrow(()->SourceWorkspace.conflict("SOURCE_CHAIN_RESULT_UNAVAILABLE"));
    }
    private SourceAnalysisChainRepository.Chain require(UUID project,UUID id) {
        return chains.find(project,id).orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"SOURCE_CHAIN_NOT_FOUND","任务链不存在",Map.of("messageEn","Source analysis chain not found")));
    }
    private Map<String,Object> response(SourceAnalysisChainRepository.Chain chain,UUID actor) {
        var result=new LinkedHashMap<String,Object>();result.put("chainId",chain.id());result.put("confirmationId",chain.confirmationId());result.put("actorId",chain.actorId());
        result.put("version",chain.version());result.put("status",chain.state());result.put("sourceBaseline",identity(chain));result.put("afterConfirm",chain.input().get("afterConfirm"));
        result.put("scanOptions",chain.input().get("scanOptions"));result.put("steps",chains.steps(chain.id()));result.put("reasonCode",chain.reasonCode());
        var reason=chain.reasonCode()==null?null:SourceWorkspace.conflict(chain.reasonCode());
        result.put("message",reason==null?null:reason.getMessage());
        result.put("messageEn",reason==null?null:reason.details().get("messageEn"));
        result.put("canResume",actor.equals(chain.actorId()) && (chain.state()==BLOCKED || chain.state()==FAILED));return result;
    }
}
