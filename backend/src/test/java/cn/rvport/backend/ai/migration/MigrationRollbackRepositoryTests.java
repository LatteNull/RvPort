package cn.rvport.backend.ai.migration;

import static org.assertj.core.api.Assertions.*;

import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.testfixture.JooqMockDatabase;
import java.util.*;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class MigrationRollbackRepositoryTests {
    private final UUID id=UUID.randomUUID(),run=UUID.randomUUID(),project=UUID.randomUUID(),actor=UUID.randomUUID(),session=UUID.randomUUID();
    private MigrationRollbackRepository.Operation operation() {
        return new MigrationRollbackRepository.Operation(id,run,project,actor,session,"key","hash","hard","target","prior","marker",3,2,"PUBLISHED",
                JSONB.valueOf("{\"head\":\"new\"}"),null,"retry");
    }

    @Test void loadsRecoveryReceiptsAndScopesIdempotentLookupToActor() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repository=new MigrationRollbackRepository(db.dsl());var operation=operation();
            enqueue(db);assertThat(repository.find(run,actor,"key")).contains(operation);
            assertThat(db.lastExecution().bindings()).containsExactly(run,actor,"key");
            enqueue(db);assertThat(repository.get(id)).isEqualTo(operation);
            assertThat(db.lastExecution().bindings()).containsExactly(id);
            enqueue(db);assertThat(repository.pending()).containsExactly(operation);
            assertThat(db.lastExecution().sql()).contains("'PREPARING','PREPARED','PUBLISHED'","limit 50");
            db.enqueueResult(db.result(new Field<?>[]{DSL.field("id",UUID.class)}));
            assertThat(repository.find(run,actor,"absent")).isEmpty();
            db.enqueueResult(db.result(new Field<?>[]{DSL.field("id",UUID.class)}));
            assertThatThrownBy(()->repository.get(id)).isInstanceOf(NoSuchElementException.class);
            db.enqueueResult(db.result(new Field<?>[]{DSL.field("version",Long.class)},new Object[]{4L}));
            assertThat(repository.nextVersion(run)).isEqualTo(4L);
            assertThat(db.lastExecution().bindings()).containsExactly(run);
            db.verifyComplete();
        }
    }

    @Test void terminalGateChecksBothRunAndTaskBeforeAllowingRollback() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repository=new MigrationRollbackRepository(db.dsl());
            for(boolean exists:new boolean[]{true,false}) {
                db.enqueueResult(db.result(new Field<?>[]{DSL.field("exists",Boolean.class)},new Object[]{exists}));
                assertThat(repository.active(run)).isEqualTo(exists);
                assertThat(db.lastExecution().sql()).contains("state in ('PREPARING','PREPARED','PUBLISHED')");
                db.enqueueResult(db.result(new Field<?>[]{DSL.field("exists",Boolean.class)},new Object[]{exists}));
                if(exists) repository.requireTerminal(run);
                else assertCode(()->repository.requireTerminal(run),"AI_MIGRATION_RUN_ACTIVE");
                assertThat(db.lastExecution().sql()).contains("r.status in ('SUCCEEDED','FAILED','CANCELLED','TIMEOUT')","t.status in ('SUCCEEDED','FAILED','CANCELLED','TIMEOUT')");
                assertThat(db.lastExecution().bindings()).containsExactly(run);
            }
            db.verifyComplete();
        }
    }

    @Test void stateTransitionsUseCompareAndSetAndNeverUpdateSummaryAfterLostCompletion() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repository=new MigrationRollbackRepository(db.dsl());var operation=operation();
            var response=JSONB.valueOf("{\"ok\":true}");var summary=JSONB.valueOf("{\"version\":3}");
            db.enqueueRows(1);repository.insert(operation);
            assertThat(db.lastExecution().bindings()).containsExactly(id,run,project,actor,session,"key","hash","hard","target","prior",3L,2L);
            db.enqueueRows(1);repository.prepared(operation,"marker");
            assertThat(db.lastExecution().sql()).contains("state='PREPARING'");
            assertThat(db.lastExecution().bindings()).containsExactly("marker",id);
            db.enqueueRows(0);assertCode(()->repository.prepared(operation,"marker"),"SOURCE_WORKSPACE_CHANGED");
            db.enqueueRows(1);repository.published(operation,response,4);
            assertThat(db.lastExecution().sql()).contains("state='PREPARED'");
            assertThat(db.lastExecution().bindings()).containsExactly(response.data(),4L,id);
            db.enqueueRows(0);assertCode(()->repository.published(operation,response,4),"SOURCE_WORKSPACE_CHANGED");
            int before=db.executions().size();
            db.enqueueRows(0);assertCode(()->repository.complete(operation,response,summary),"SOURCE_WORKSPACE_CHANGED");
            assertThat(db.executions()).hasSize(before+1);
            assertThat(db.lastExecution().sql()).contains("state='PUBLISHED'").doesNotContain("update ai_migration_runs");
            db.enqueueRows(1).enqueueRows(1);repository.complete(operation,response,summary);
            assertThat(db.lastExecution().sql()).contains("update ai_migration_runs set summary=coalesce(summary");
            assertThat(db.lastExecution().bindings()).containsExactly(summary.data(),run);
            db.enqueueRows(1);repository.diagnostic(id,"RECOVERY");
            assertThat(db.lastExecution().sql()).contains("state<>'COMPLETED'");
            assertThat(db.lastExecution().bindings()).containsExactly("RECOVERY",id);
            db.enqueueRows(1);repository.fail(id,"INVALID");
            assertThat(db.lastExecution().sql()).contains("state in ('PREPARING','PREPARED')");
            assertThat(db.lastExecution().bindings()).containsExactly("INVALID",id);
            db.verifyComplete();
        }
    }

    private void enqueue(JooqMockDatabase db) {
        var op=operation();
        db.enqueueResult(db.result(new Field<?>[]{DSL.field("id",UUID.class),DSL.field("run_id",UUID.class),DSL.field("project_id",UUID.class),
                DSL.field("actor_id",UUID.class),DSL.field("session_id",UUID.class),DSL.field("idempotency_key",String.class),DSL.field("request_hash",String.class),
                DSL.field("target",String.class),DSL.field("target_commit",String.class),DSL.field("prior_run_head",String.class),DSL.field("marker_commit",String.class),
                DSL.field("run_view_version",Long.class),DSL.field("effective_publication_version",Long.class),DSL.field("state",String.class),
                DSL.field("publication",JSONB.class),DSL.field("response",JSONB.class),DSL.field("reason_code",String.class)},
                new Object[]{id,run,project,actor,session,"key","hash","hard","target","prior","marker",3L,2L,"PUBLISHED",op.publication(),null,"retry"}));
    }
    private void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable action,String code) {
        assertThatThrownBy(action).isInstanceOfSatisfying(ApiException.class,error->assertThat(error.code()).isEqualTo(code));
    }
}
