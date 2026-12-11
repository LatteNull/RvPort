package cn.rvport.backend.source.baseline;

import cn.rvport.backend.task.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.jooq.JSONB;
import org.springframework.stereotype.Service;

/** 四类分析和新报告统一冻结/复检身份；不拦截历史读取和迁移自身持有的编辑租约。
 * AI_MIGRATION_VERIFY 属于迁移内部验证，由 run 谱系判断资格；平台 BUILD_VALIDATION 与
 * AUTOMATED_TEST 则独立校验冻结的验证源码及构建批次身份。 */
@Service
public class SourceTaskGate {
    private cn.rvport.backend.source.validation.ValidationSourceResolver validationSources;
    private cn.rvport.backend.source.validation.ValidationBatchRepository validationBatches;
    @org.springframework.beans.factory.annotation.Autowired
    void configureValidation(cn.rvport.backend.source.validation.ValidationSourceResolver sources,
            cn.rvport.backend.source.validation.ValidationBatchRepository batches) {
        validationSources=sources; validationBatches=batches;
    }
    private static final Set<String> TYPES=Set.of(RvPortTaskTypes.KB_SCAN,RvPortTaskTypes.DEPENDENCY_ANALYSIS,
            RvPortTaskTypes.MEMORY_ORDER_ANALYSIS,RvPortTaskTypes.FLOATING_POINT_ANALYSIS,RvPortTaskTypes.REPORT_GENERATE,
            RvPortTaskTypes.AI_MIGRATION);
    private static final Set<String> VALIDATIONS=Set.of(RvPortTaskTypes.SOURCE_DEPLOY,RvPortTaskTypes.BUILD_VALIDATION,RvPortTaskTypes.AUTOMATED_TEST);
    private final SourceBaselineEligibility eligibility;
    private final ObjectMapper mapper;
    private final SourceAiResultRepository results;
    private final SourceRepairRepository sessions;
    private final SourceWorkspaceRepository workspaces;
    public SourceTaskGate(SourceBaselineEligibility eligibility,ObjectMapper mapper) {this(eligibility,mapper,null,null,null);}
    @org.springframework.beans.factory.annotation.Autowired
    public SourceTaskGate(SourceBaselineEligibility eligibility,ObjectMapper mapper,SourceAiResultRepository results,
            SourceRepairRepository sessions,SourceWorkspaceRepository workspaces) {
        this.eligibility=eligibility;this.mapper=mapper;this.results=results;this.sessions=sessions;this.workspaces=workspaces;
    }
    /** AI 恢复只接受同一服务端任务的已验证结果或它自己留下的租约，不相信输入中的绕过标记。 */
    public void requireExecution(TaskView task,JSONB input) {
        if(RvPortTaskTypes.AI_MIGRATION.equals(task.type()) && results!=null) {
            results.requireNoRollback(task.id());
            var result=results.find(task.projectId(),task.id()).orElse(null);
            if(result!=null && result.actorId().equals(task.createdBy()))return;
            var session=sessions.active(task.projectId()).orElse(null);
            var workspace=workspaces.find(task.projectId()).orElse(null);
            if(session!=null && session.kind()==SourceRepairSession.Kind.AI_REPAIR && task.id().equals(session.taskId())
                    && task.createdBy().equals(session.actorId()) && workspace!=null) {
                var expected=identity(task.projectId(),input);
                if(expected.equals(SourceBaselineEligibility.identity(workspace)) && session.expectedHead().equals(workspace.headCommit()))return;
            }
        }
        requireExecution(task.projectId(),task.type(),input);
    }
    public TaskCreateCommand freeze(TaskCreateCommand command) {
        if(VALIDATIONS.contains(command.type()) && workspaces!=null) {
            workspaces.lockProject(command.projectId());
            if(validationInput(command.type(),mapper.valueToTree(command.inputSnapshot()))) {
                requireValidation(command.projectId(),mapper.valueToTree(command.inputSnapshot()));return command;
            }
            requireConfirmedValidation(command.projectId(),command.inputSnapshot().get("sourceRevisionId"));return command;
        }
        if(!TYPES.contains(command.type()))return command;
        UUID source;
        try {source=UUID.fromString(String.valueOf(command.inputSnapshot().get("sourceRevisionId")));}
        catch(IllegalArgumentException|NullPointerException ex) {throw SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED");}
        var identity=eligibility.lockAndRequireReady(command.projectId(),source);
        Map<String,Object> input=new LinkedHashMap<>(command.inputSnapshot());input.put("sourceBaseline",identity);
        return new TaskCreateCommand(command.projectId(),command.type(),input,command.createdBy(),command.timeoutSeconds(),command.message(),
                command.stageId(),command.resourceType(),command.resourceId(),command.resourceMode(),command.environmentRole());
    }
    public void requireExecution(UUID project,String type,JSONB input) {
        if(VALIDATIONS.contains(type) && workspaces!=null) {
            try {
                var root=mapper.readTree(input.data());
                if(validationInput(type,root)) { requireValidation(project,root); return; }
                requireConfirmedValidation(project,root.path("sourceRevisionId").asText());
            }
            catch(java.io.IOException|NullPointerException ex) {throw SourceWorkspace.conflict("SOURCE_VALIDATION_BASELINE_REQUIRED");}
            return;
        }
        if(!TYPES.contains(type))return;
        eligibility.requireUnchanged(identity(project,input));
    }
    private boolean validationInput(String type,com.fasterxml.jackson.databind.JsonNode root) {
        return validationSources!=null && (RvPortTaskTypes.AUTOMATED_TEST.equals(type)
                || (RvPortTaskTypes.BUILD_VALIDATION.equals(type) && !"SOURCE_ONLY".equals(root.path("buildScope").asText())));
    }
    private void requireValidation(UUID project,com.fasterxml.jackson.databind.JsonNode root) {
        cn.rvport.backend.source.validation.ValidationSourceSnapshot snapshot;
        UUID batch;
        try {
            snapshot=mapper.treeToValue(root.get("validationSource"),cn.rvport.backend.source.validation.ValidationSourceSnapshot.class);
            batch=UUID.fromString(root.path("buildBatchId").asText());
            if(snapshot==null || !project.equals(snapshot.projectId())
                    || !snapshot.sourceRevisionId().toString().equals(root.path("sourceRevisionId").asText())
                    || snapshot.runtimeEnvironmentVersion()!=root.path("environmentConfigVersion").asLong()
                    || !validationBatches.matches(project,batch,snapshot))
                throw cn.rvport.backend.source.validation.ValidationSourceErrors.unavailable();
        } catch(java.io.IOException|IllegalArgumentException|NullPointerException e) {
            throw cn.rvport.backend.source.validation.ValidationSourceErrors.unavailable();
        }
        validationSources.requireUnchanged(snapshot);
    }
    private void requireConfirmedValidation(UUID project,Object source) {
        UUID revision;
        try {revision=UUID.fromString(Objects.toString(source,""));}
        catch(IllegalArgumentException ex) {throw SourceWorkspace.conflict("SOURCE_VALIDATION_BASELINE_REQUIRED");}
        if(!workspaces.confirmedForValidation(project,revision))throw SourceWorkspace.conflict("SOURCE_VALIDATION_BASELINE_REQUIRED");
    }
    private SourceBaselineEligibility.Identity identity(UUID project,JSONB input) {
        SourceBaselineEligibility.Identity identity;
        try {
            var root=mapper.readTree(input.data());identity=mapper.treeToValue(root.get("sourceBaseline"),SourceBaselineEligibility.Identity.class);
            if(identity==null || !project.equals(identity.projectId()) || !identity.sourceRevisionId().toString().equals(root.path("sourceRevisionId").asText()))
                throw new IllegalArgumentException("source identity mismatch");
        } catch(java.io.IOException|IllegalArgumentException|NullPointerException ex) {throw SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED");}
        return identity;
    }
}
