package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.testfixture.JooqMockDatabase;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class SourceAnalysisChainRepositoryTests {
    private final UUID id=UUID.randomUUID(),project=UUID.randomUUID(),confirmation=UUID.randomUUID(),actor=UUID.randomUUID();
    private final ObjectMapper mapper=new ObjectMapper();
    private SourceAnalysisChainRepository.Chain chain() {
        return new SourceAnalysisChainRepository.Chain(id,project,confirmation,actor,3,
                SourceAnalysisChainRepository.State.PENDING_KB,Map.of("baselineGeneration",2),Map.of("contextHash","context"),null);
    }

    @Test void readsScopedChainAndStepIdentitiesWithoutLosingRecoveryGuards() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repository=new SourceAnalysisChainRepository(db.dsl(),mapper);
            enqueueChain(db,"{\"baselineGeneration\":2}");assertThat(repository.find(project,id)).contains(chain());
            assertThat(db.lastExecution().bindings()).containsExactly(project,id);
            enqueueChain(db,"{\"baselineGeneration\":2}");assertThat(repository.pending()).containsExactly(chain());
            assertThat(db.lastExecution().sql()).contains("'PENDING_KB','KB_RUNNING','PENDING_REPORT','REPORT_RUNNING'","limit 100");
            UUID report=UUID.randomUUID();
            enqueueChain(db,"{\"baselineGeneration\":2}");assertThat(repository.forReport(project,report)).contains(chain());
            assertThat(db.lastExecution().bindings()).containsExactly(project,report);
            assertThat(db.lastExecution().sql()).contains("c.project_id=?","s.step='REPORT'","s.run_id=?");
            db.enqueueResult(db.result(new Field<?>[]{DSL.field("id",UUID.class)}));
            assertThat(repository.find(project,id)).isEmpty();
            UUID task=UUID.randomUUID();enqueueSteps(db,"KB",task,report);
            assertThat(repository.steps(id)).containsExactly(new SourceAnalysisChainRepository.Step("KB",task,report,2,"QUEUED"));
            assertThat(db.lastExecution().bindings()).containsExactly(id);
            db.verifyComplete();
        }
    }

    @Test void queuedStepsPreserveTaskOwnershipAndFenceChainVersion() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repository=new SourceAnalysisChainRepository(db.dsl(),mapper);
            UUID task=UUID.randomUUID(),run=UUID.randomUUID();
            for(String step:List.of("KB","REPORT")) {
                for(int updated:new int[]{1,0}) {
                    int before=db.executions().size();
                    db.enqueueRows(1);enqueueSteps(db,step,task,run);db.enqueueRows(updated);
                    if(updated==1)repository.queued(chain(),step,task,run,Map.of("contextHash","context"));
                    else assertConflict(()->repository.queued(chain(),step,task,run,Map.of("contextHash","context")));
                    assertThat(db.executions().get(before).sql()).contains("status in ('FAILED','CANCELLED')","task_id is null");
                    assertThat(db.executions().get(before).bindings()).containsExactly(id,step,task,run);
                    assertThat(db.lastExecution().bindings()).containsExactly(step+"_RUNNING","{\"contextHash\":\"context\"}",project,id,3L);
                    assertThat(db.lastExecution().sql()).contains("where project_id=? and id=? and version=?");
                }
            }
            int before=db.executions().size();
            db.enqueueRows(0);enqueueSteps(db,"KB",UUID.randomUUID(),run);
            assertConflict(()->repository.queued(chain(),"KB",task,run,Map.of()));
            assertThat(db.executions()).hasSize(before+2);
            assertThat(db.lastExecution().sql()).startsWith("select * from source_baseline_chain_steps");
            db.verifyComplete();
        }
    }

    @Test void statusTransitionsRejectStaleVersionsAndFinishOnlyTheSelectedStep() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repository=new SourceAnalysisChainRepository(db.dsl(),mapper);
            db.enqueueRows(1);repository.transition(chain(),SourceAnalysisChainRepository.State.BLOCKED,"INPUT_CHANGED");
            assertThat(db.lastExecution().bindings()).containsExactly("BLOCKED","INPUT_CHANGED",project,id,3L);
            assertThat(db.lastExecution().sql()).contains("version=version+1","where project_id=? and id=? and version=?");
            db.enqueueRows(0);assertConflict(()->repository.transition(chain(),SourceAnalysisChainRepository.State.SUPERSEDED,"INPUT_CHANGED"));
            db.enqueueRows(1);repository.finishStep(id,"KB","SUCCEEDED");
            assertThat(db.lastExecution().bindings()).containsExactly("SUCCEEDED",id,"KB");
            assertThat(db.lastExecution().sql()).contains("where chain_id=? and step=?");
            db.verifyComplete();
        }
    }

    @Test void corruptPersistedInputOrUnserializableGuardDoesNotAdvanceTheChain() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repository=new SourceAnalysisChainRepository(db.dsl(),mapper);
            enqueueChain(db,"not-json");
            assertThatThrownBy(()->repository.find(project,id)).isInstanceOf(IllegalStateException.class).hasMessage("SOURCE_CHAIN_INVALID");
            var brokenMapper=mock(ObjectMapper.class);
            when(brokenMapper.writeValueAsString(any())).thenThrow(new JsonProcessingException("broken guard"){});
            var broken=new SourceAnalysisChainRepository(db.dsl(),brokenMapper);UUID task=UUID.randomUUID(),run=UUID.randomUUID();
            int before=db.executions().size();
            db.enqueueRows(1);enqueueSteps(db,"REPORT",task,run);
            assertThatThrownBy(()->broken.queued(chain(),"REPORT",task,run,Map.of())).isInstanceOf(IllegalArgumentException.class).hasMessage("SOURCE_CHAIN_INVALID");
            assertThat(db.executions()).hasSize(before+2);
            db.verifyComplete();
        }
    }

    private void enqueueChain(JooqMockDatabase db,String input) {
        db.enqueueResult(db.result(new Field<?>[]{DSL.field("id",UUID.class),DSL.field("project_id",UUID.class),DSL.field("confirmation_id",UUID.class),
                DSL.field("actor_id",UUID.class),DSL.field("version",Long.class),DSL.field("status",String.class),DSL.field("input_snapshot",JSONB.class),
                DSL.field("report_guard",JSONB.class),DSL.field("reason_code",String.class)},
                new Object[]{id,project,confirmation,actor,3L,"PENDING_KB",JSONB.valueOf(input),JSONB.valueOf("{\"contextHash\":\"context\"}"),null}));
    }
    private void enqueueSteps(JooqMockDatabase db,String step,UUID task,UUID run) {
        db.enqueueResult(db.result(new Field<?>[]{DSL.field("step",String.class),DSL.field("task_id",UUID.class),DSL.field("run_id",UUID.class),
                DSL.field("version",Long.class),DSL.field("status",String.class)},new Object[]{step,task,run,2L,"QUEUED"}));
    }
    private void assertConflict(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(ApiException.class,error->assertThat(error.code()).isEqualTo("SOURCE_CHAIN_CHANGED"));
    }
}
