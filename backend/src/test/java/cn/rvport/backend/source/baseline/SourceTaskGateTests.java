package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static cn.rvport.backend.source.baseline.SourceWorkspaceTests.*;
import cn.rvport.backend.task.TaskCreateCommand;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.jooq.JSONB;
import org.junit.jupiter.api.Test;

class SourceTaskGateTests {
    @Test void validationFreezesCandidateButKeepsStandaloneAndSourceOnlyConfirmedGate()throws Exception {
        var resolver=mock(cn.rvport.backend.source.validation.ValidationSourceResolver.class);
        var batches=mock(cn.rvport.backend.source.validation.ValidationBatchRepository.class);
        var wired=new SourceTaskGate(new SourceBaselineEligibility(repository),mapper,mock(SourceAiResultRepository.class),mock(SourceRepairRepository.class),repository);
        wired.configureValidation(resolver,batches);
        var batch=UUID.randomUUID();
        var snapshot=new cn.rvport.backend.source.validation.ValidationSourceSnapshot(PROJECT,HEAD,B,B,"MANUAL_REPAIR",UUID.randomUUID(),null,null,
                "c".repeat(64),cn.rvport.backend.source.validation.ValidationSourceSnapshot.Mode.CURRENT,2,List.of());
        when(batches.matches(PROJECT,batch,snapshot)).thenReturn(true);
        var valid=Map.<String,Object>of("sourceRevisionId",HEAD,"environmentConfigVersion",2,"validationSource",snapshot,"buildBatchId",batch,"buildScope","BOTH");
        for(String type:List.of("BUILD_VALIDATION","AUTOMATED_TEST")) {
            var input=command(type,valid);assertThat(wired.freeze(input)).isSameAs(input);
            wired.requireExecution(PROJECT,type,JSONB.valueOf(mapper.writeValueAsString(valid)));
            for(String field:List.of("validationSource","buildBatchId","sourceRevisionId","environmentConfigVersion")) {
                var broken=new LinkedHashMap<>(valid);broken.remove(field);
                assertThatThrownBy(()->wired.freeze(command(type,broken))).as(field).extracting("code").isEqualTo("BUILD_VALIDATION_IDENTITY_UNAVAILABLE");
            }
            var foreign=mapper.convertValue(snapshot,new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>(){});
            foreign.put("projectId",UUID.randomUUID());var broken=new LinkedHashMap<>(valid);broken.put("validationSource",foreign);
            assertThatThrownBy(()->wired.freeze(command(type,broken))).extracting("code").isEqualTo("BUILD_VALIDATION_IDENTITY_UNAVAILABLE");
        }
        when(batches.matches(PROJECT,batch,snapshot)).thenReturn(false);
        assertThatThrownBy(()->wired.freeze(command("BUILD_VALIDATION",valid))).extracting("code").isEqualTo("BUILD_VALIDATION_IDENTITY_UNAVAILABLE");
        assertThatThrownBy(()->wired.freeze(command("SOURCE_DEPLOY",valid))).extracting("code").isEqualTo("SOURCE_VALIDATION_BASELINE_REQUIRED");
        var sourceOnly=new LinkedHashMap<>(valid);sourceOnly.put("buildScope","SOURCE_ONLY");
        assertThatThrownBy(()->wired.freeze(command("BUILD_VALIDATION",sourceOnly))).extracting("code").isEqualTo("SOURCE_VALIDATION_BASELINE_REQUIRED");
        verify(resolver,times(4)).requireUnchanged(snapshot);
    }
    @Test void validationUsesConfirmedHistoricalIdentityWithoutPendingWorkspaceReadinessGate()throws Exception {
        var wired=new SourceTaskGate(new SourceBaselineEligibility(repository),mapper,mock(SourceAiResultRepository.class),mock(SourceRepairRepository.class),repository);
        when(repository.confirmedForValidation(PROJECT,BASE)).thenReturn(true);
        for(String type:List.of("SOURCE_DEPLOY","BUILD_VALIDATION","AUTOMATED_TEST")) {
            var input=command(type,Map.of("sourceRevisionId",BASE));assertThat(wired.freeze(input)).isSameAs(input);
            wired.requireExecution(PROJECT,type,JSONB.valueOf(mapper.writeValueAsString(input.inputSnapshot())));
            assertThatThrownBy(()->wired.freeze(command(type,Map.of("sourceRevisionId",HEAD)))).extracting("code").isEqualTo("SOURCE_VALIDATION_BASELINE_REQUIRED");
            for(String raw:List.of("{}","{","{\"sourceRevisionId\":\""+HEAD+"\"}"))
                assertThatThrownBy(()->wired.requireExecution(PROJECT,type,JSONB.valueOf(raw))).extracting("code").isEqualTo("SOURCE_VALIDATION_BASELINE_REQUIRED");
            assertThatThrownBy(()->wired.requireExecution(PROJECT,type,null)).extracting("code").isEqualTo("SOURCE_VALIDATION_BASELINE_REQUIRED");
            assertThatThrownBy(()->wired.freeze(command(type,Map.of()))).extracting("code").isEqualTo("SOURCE_VALIDATION_BASELINE_REQUIRED");
        }
        verify(repository,never()).find(any());
        assertThat(new cn.rvport.backend.worker.TaskRetryPolicy().shouldRetry("SOURCE_VALIDATION_BASELINE_REQUIRED")).isFalse();
        assertThat(SourceWorkspace.conflict("SOURCE_VALIDATION_BASELINE_REQUIRED").details()).containsKey("messageEn");
    }
    @Test void onlyActualAiTaskCanResumeItsOwnLeaseOrValidatedPublication()throws Exception {
        var results=mock(SourceAiResultRepository.class);var sessions=mock(SourceRepairRepository.class);
        var wired=new SourceTaskGate(new SourceBaselineEligibility(repository),mapper,results,sessions,repository);
        var taskId=UUID.randomUUID();var actor=UUID.randomUUID();
        var task=new cn.rvport.backend.task.TaskView(taskId,PROJECT,"AI_MIGRATION",cn.rvport.backend.task.TaskStatus.RUNNING,0,null,actor,null,null,null,null,600,null,null,0);
        var editing=workspace(SourceWorkspace.State.EDITING,false);when(repository.find(PROJECT)).thenReturn(Optional.of(editing));
        var input=JSONB.valueOf(mapper.writeValueAsString(Map.of("sourceRevisionId",BASE,"sourceBaseline",SourceBaselineEligibility.identity(editing))));
        assertThatThrownBy(()->wired.requireExecution(task,input)).hasMessageContaining("编辑");
        var lease=new SourceRepairSession(UUID.randomUUID(),PROJECT,actor,taskId,UUID.randomUUID(),SourceRepairSession.Kind.AI_REPAIR,A,editing.version(),editing.leaseGeneration(),SourceRepairSession.Status.ACTIVE,java.time.OffsetDateTime.now().plusMinutes(15),"private");
        when(sessions.active(PROJECT)).thenReturn(Optional.of(lease));wired.requireExecution(task,input);
        assertThatThrownBy(()->wired.requireExecution(task,JSONB.valueOf("{}"))).hasMessageContaining("替代");
        when(sessions.active(PROJECT)).thenReturn(Optional.empty());
        when(results.find(PROJECT,taskId)).thenReturn(Optional.of(new SourceAiResultRepository.Result(UUID.randomUUID(),taskId,PROJECT,actor,"hash",lease.id(),A,A,A,A,A,"path","hash",null)));
        wired.requireExecution(task,input);
        // 其他任务仍经过正常门禁，不能借用本任务检查点。
        var other=new cn.rvport.backend.task.TaskView(UUID.randomUUID(),PROJECT,"AI_MIGRATION",cn.rvport.backend.task.TaskStatus.RUNNING,0,null,actor,null,null,null,null,600,null,null,0);
        assertThatThrownBy(()->wired.requireExecution(other,input)).hasMessageContaining("编辑");
    }
    final SourceWorkspaceRepository repository=mock(SourceWorkspaceRepository.class);
    final ObjectMapper mapper=new ObjectMapper();
    final SourceTaskGate gate=new SourceTaskGate(new SourceBaselineEligibility(repository),mapper);
    final List<String> guarded=List.of("KB_SCAN","DEPENDENCY_ANALYSIS","MEMORY_ORDER_ANALYSIS","FLOATING_POINT_ANALYSIS","REPORT_GENERATE","AI_MIGRATION");
    @Test void readinessExplainsEverySourceStateAndDoesNotTreatOldRevisionAsReady() {
        var service=new SourceBaselineEligibility(repository);
        assertThat(service.readiness(PROJECT,BASE).reasonCode()).isEqualTo("SOURCE_WORKSPACE_UNINITIALIZED");
        for(var state:SourceWorkspace.State.values()) {
            var workspace=workspace(state,state==SourceWorkspace.State.BASELINE_PENDING);
            when(repository.find(PROJECT)).thenReturn(Optional.of(workspace));
            var result=service.readiness(PROJECT,BASE);
            if(state==SourceWorkspace.State.READY)assertThat(result.status()).isEqualTo(cn.rvport.backend.workflow.StagePrerequisiteStatus.SATISFIED);
            else {assertThat(result.status()).isEqualTo(cn.rvport.backend.workflow.StagePrerequisiteStatus.UNAVAILABLE);assertThat(result.details()).containsKeys("message","messageEn");}
        }
        when(repository.find(PROJECT)).thenReturn(Optional.of(workspace(SourceWorkspace.State.READY,false)));
        assertThat(service.readiness(PROJECT,HEAD).reasonCode()).isEqualTo("SOURCE_INPUT_SUPERSEDED");
        assertThat(service.readiness(PROJECT,null).reasonCode()).isEqualTo("SOURCE_INPUT_SUPERSEDED");
    }
    @Test void creationAndExecutionUseSameIdentityForEveryAnalysisAndReport() throws Exception {
        var workspace=workspace(SourceWorkspace.State.READY,false);when(repository.find(PROJECT)).thenReturn(Optional.of(workspace));
        for(String type:guarded) {
            var original=command(type,Map.of("sourceRevisionId",BASE,"sourceBaseline","untrusted"));
            var frozen=gate.freeze(original);assertThat(original.inputSnapshot().get("sourceBaseline")).isEqualTo("untrusted");
            assertThat(frozen.inputSnapshot().get("sourceBaseline")).isEqualTo(SourceBaselineEligibility.identity(workspace));
            assertThat(frozen.createdBy()).isEqualTo(PROJECT);assertThat(frozen.type()).isEqualTo(type);
            gate.requireExecution(PROJECT,type,JSONB.valueOf(mapper.writeValueAsString(frozen.inputSnapshot())));
        }
        verify(repository,times(guarded.size())).lockProject(PROJECT);
    }
    @Test void editingPendingRecoveryAndUninitializedBlockCreationWithoutX86Prerequisite() {
        for(String type:guarded) {
            when(repository.find(PROJECT)).thenReturn(Optional.empty());
            assertThatThrownBy(()->gate.freeze(command(type,Map.of("sourceRevisionId",BASE)))).hasMessageContaining("初始化");
            for(var state:List.of(SourceWorkspace.State.BASELINE_PENDING,SourceWorkspace.State.EDITING,SourceWorkspace.State.RECOVERY_REQUIRED)) {
                when(repository.find(PROJECT)).thenReturn(Optional.of(workspace(state,state==SourceWorkspace.State.BASELINE_PENDING)));
                assertThatThrownBy(()->gate.freeze(command(type,Map.of("sourceRevisionId",BASE)))).isInstanceOf(cn.rvport.backend.common.error.ApiException.class);
            }
        }
        when(repository.find(PROJECT)).thenReturn(Optional.of(workspace(SourceWorkspace.State.READY,false)));
        assertThatThrownBy(()->gate.freeze(command("KB_SCAN",Map.of("sourceRevisionId",HEAD)))).hasMessageContaining("替代");
        for(Map<String,Object> invalid:List.of(Map.<String,Object>of(),Map.<String,Object>of("sourceRevisionId","bad")))
            assertThatThrownBy(()->gate.freeze(command("KB_SCAN",invalid))).hasMessageContaining("替代");
    }
    @Test void executionRejectsTamperedProjectSourceOrGenerationAndAcceptsAbortedEditingVersionIncrement() throws Exception {
        var workspace=workspace(SourceWorkspace.State.READY,false);when(repository.find(PROJECT)).thenReturn(Optional.of(workspace));
        var frozen=gate.freeze(command("KB_SCAN",Map.of("sourceRevisionId",BASE)));
        String input=mapper.writeValueAsString(frozen.inputSnapshot());
        for(String invalid:List.of("{}","{",input.replace(PROJECT.toString(),UUID.randomUUID().toString()),
                input.replace("\"baselineGeneration\":"+workspace.baselineGeneration(),"\"baselineGeneration\":99")))
            assertThatThrownBy(()->gate.requireExecution(PROJECT,"KB_SCAN",JSONB.valueOf(invalid))).hasMessageContaining("替代");
        assertThatThrownBy(()->gate.requireExecution(PROJECT,"KB_SCAN",null)).hasMessageContaining("替代");
        var later=new SourceWorkspace(PROJECT,workspace.originType(),A,A,A,BASE,BASE,SourceWorkspace.State.READY,workspace.version()+2,
                workspace.baselineGeneration(),workspace.leaseGeneration()+1,"private");
        when(repository.find(PROJECT)).thenReturn(Optional.of(later));gate.requireExecution(PROJECT,"KB_SCAN",JSONB.valueOf(input));
    }
    @Test void buildTestsAndDeployDoNotGetAnExtraGateFromThisComponent() {
        for(String type:List.of("BUILD_VALIDATION","AUTOMATED_TEST","SOURCE_DEPLOY")) {
            var command=command(type,Map.of());assertThat(gate.freeze(command)).isSameAs(command);gate.requireExecution(PROJECT,type,null);
        }
        verifyNoInteractions(repository);
        var retry=new cn.rvport.backend.worker.TaskRetryPolicy();
        for(String code:List.of("SOURCE_INPUT_SUPERSEDED","SOURCE_BASELINE_PENDING","SOURCE_WORKSPACE_UNINITIALIZED"))assertThat(retry.shouldRetry(code)).isFalse();
        assertThat(retry.shouldRetry("SOURCE_WORKSPACE_EDITING")).isFalse();
    }
    @Test void handlerDtosIgnoreOnlyTheSharedEnvelopeField() throws Exception {
        for(Class<?> type:List.of(cn.rvport.backend.kb.KbScanInput.class,cn.rvport.backend.analysis.SpecializedAnalysisTaskInput.class,
                cn.rvport.backend.report.ReportGenerateInput.class,cn.rvport.backend.ai.migration.AiMigrationInput.class)) {
            assertThat(mapper.readValue("{\"sourceBaseline\":{\"headCommit\":\"fixed\"}}",type)).isNotNull();
            assertThatThrownBy(()->mapper.readValue("{\"forged\":true}",type)).isInstanceOf(com.fasterxml.jackson.core.JsonProcessingException.class);
        }
        // 依赖分析的旧任务协议原本允许额外元数据，保持既有行为。
        assertThat(mapper.readValue("{\"sourceBaseline\":{}}",cn.rvport.backend.dependency.DependencyAnalysisTaskInput.class)).isNotNull();
    }
    private TaskCreateCommand command(String type,Map<String,?> input) {return new TaskCreateCommand(PROJECT,type,input,PROJECT,60,"任务");}
    @Test void verificationLeavesSourceGateFrostLineageOwnsEligibility() throws Exception {
        // 修订 1：AI_MIGRATION_VERIFY 移出冻结组——freeze 不注入 sourceBaseline（原样返回同一命令）、
        // requireUnchanged 不校验；无 sourceRevisionId/空输入/null 输入均不抛（资格由
        // AiMigrationService 谱系判定，见 AiMigrationVerificationServiceTests）。
        var verifyInput=Map.<String,Object>of("migrationRunId",UUID.randomUUID().toString());
        var command=command("AI_MIGRATION_VERIFY",verifyInput);
        assertThat(gate.freeze(command)).isSameAs(command);
        assertThat(gate.freeze(command("AI_MIGRATION_VERIFY",Map.of())).inputSnapshot()).isEmpty();
        gate.requireExecution(PROJECT,"AI_MIGRATION_VERIFY",JSONB.valueOf(mapper.writeValueAsString(verifyInput)));
        gate.requireExecution(PROJECT,"AI_MIGRATION_VERIFY",JSONB.valueOf("{}"));
        gate.requireExecution(PROJECT,"AI_MIGRATION_VERIFY",null);
        verifyNoInteractions(repository);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"owned","foreign-task","foreign-actor","manual","no-workspace","changed-head","changed-identity"})
    void migrationRecoveryOnlyUsesItsOwnLeaseAndOriginalFixedIdentity(String scenario)throws Exception {
        var eligibility=mock(SourceBaselineEligibility.class);var results=mock(SourceAiResultRepository.class);var sessions=mock(SourceRepairRepository.class);
        var gate=new SourceTaskGate(eligibility,mapper,results,sessions,repository);UUID taskId=UUID.randomUUID();
        var task=new cn.rvport.backend.task.TaskView(taskId,PROJECT,"AI_MIGRATION",cn.rvport.backend.task.TaskStatus.RUNNING,0,null,PROJECT,null,null,null,null,60,null,null,0);
        var workspace=workspace(SourceWorkspace.State.EDITING,false);
        var identity=SourceBaselineEligibility.identity(workspace);var input=JSONB.valueOf(mapper.writeValueAsString(Map.of("sourceRevisionId",BASE,"sourceBaseline",identity)));
        var session=new SourceRepairSession(UUID.randomUUID(),PROJECT,scenario.equals("foreign-actor")?UUID.randomUUID():PROJECT,
                scenario.equals("foreign-task")?UUID.randomUUID():taskId,UUID.randomUUID(),scenario.equals("manual")?SourceRepairSession.Kind.MANUAL_REPAIR:SourceRepairSession.Kind.AI_REPAIR,
                scenario.equals("changed-head")?B:A,workspace.version(),Math.max(1,workspace.leaseGeneration()),SourceRepairSession.Status.ACTIVE,
                java.time.OffsetDateTime.now().plusMinutes(1),"private");
        when(sessions.active(PROJECT)).thenReturn(Optional.of(session));
        if(scenario.equals("changed-identity"))workspace=new SourceWorkspace(PROJECT,"ARCHIVE",A,A,A,BASE,BASE,SourceWorkspace.State.EDITING,workspace.version(),99,workspace.leaseGeneration(),"private");
        when(repository.find(PROJECT)).thenReturn(scenario.equals("no-workspace")?Optional.empty():Optional.of(workspace));
        gate.requireExecution(task,input);verify(results).requireNoRollback(taskId);
        if(scenario.equals("owned"))verifyNoInteractions(eligibility);else verify(eligibility).requireUnchanged(identity);
    }
}
