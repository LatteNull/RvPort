package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;

import cn.rvport.backend.ai.migration.AiMigrationInput;
import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.testfixture.JooqMockDatabase;
import java.util.*;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class SourceAiResultRepositoryTests {
    private final UUID project=UUID.randomUUID(),task=UUID.randomUUID(),run=UUID.randomUUID(),actor=UUID.randomUUID(),session=UUID.randomUUID();

    @Test void reportIdentityRequiresBothCurrentRevisionsAndRejectsMissingOrMalformedIdentity() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repository=new SourceAiResultRepository(db.dsl());
            var noReport=new AiMigrationInput(project,run,null,UUID.randomUUID(),null,Map.of());
            assertCode(()->repository.requireReportIdentity(noReport),"SOURCE_MIGRATION_PUBLICATION_INVALID");
            assertThat(db.executions()).isEmpty();
            var report=UUID.randomUUID();var source=UUID.randomUUID();
            var fields=new Field<?>[]{DSL.field("review_revision",Long.class),DSL.field("migration_projection_version",Long.class)};
            for(Map<String,Object> identity:List.<Map<String,Object>>of(Map.of(),
                    Map.of("reportReviewRevision","7","reportMigrationProjectionVersion",9),
                    Map.of("reportReviewRevision",7,"reportMigrationProjectionVersion","9"),
                    Map.of("reportReviewRevision",6,"reportMigrationProjectionVersion",9),
                    Map.of("reportReviewRevision",7,"reportMigrationProjectionVersion",8))) {
                db.enqueueResult(db.result(fields,new Object[]{7L,9L}));
                assertCode(()->repository.requireReportIdentity(input(report,source,identity)),"AI_MIGRATION_REPORT_STALE");
            }
            var valid=input(report,source,Map.of("reportReviewRevision",7L,"reportMigrationProjectionVersion",9));
            db.enqueueResult(db.result(fields));
            assertCode(()->repository.requireReportIdentity(valid),"AI_MIGRATION_REPORT_STALE");
            db.enqueueResult(db.result(fields,new Object[]{7L,9L}));
            repository.requireReportIdentity(valid);
            assertThat(db.lastExecution().sql()).contains("r.project_id=?","r.source_revision_id=?","r.context_hash=?","r.publish_state='CURRENT'");
            assertThat(db.lastExecution().bindings()).containsExactly(report,project,source,"context");
            db.verifyComplete();
        }
    }

    @Test void rollbackBlocksPublicationAndCheckpointWritesRejectLostFences() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repository=new SourceAiResultRepository(db.dsl());var result=result(null);
            var fields=new Field<?>[]{DSL.field("exists",Boolean.class)};
            db.enqueueResult(db.result(fields,new Object[]{false}));repository.requireNoRollback(task);
            db.enqueueResult(db.result(fields,new Object[]{true}));
            assertCode(()->repository.requireNoRollback(task),"SOURCE_INPUT_SUPERSEDED");
            assertThat(db.lastExecution().bindings()).containsExactly(task);
            assertThat(db.lastExecution().sql()).contains("o.state<>'FAILED'");
            db.enqueueRows(1);repository.insert(result);
            assertThat(db.lastExecution().sql()).contains("s.kind='AI_REPAIR'","s.status='ACTIVE'","s.expected_head=?","on conflict do nothing");
            assertThat(db.lastExecution().bindings()).containsExactly(run,task,project,actor,"input",session,"base","snapshot","tree","run-base","run-result","payload","sha",
                    run,task,project,session,actor,"base");
            db.enqueueRows(0);assertCode(()->repository.insert(result),"SOURCE_MIGRATION_PUBLICATION_INVALID");
            var replacement=UUID.randomUUID();var response=JSONB.valueOf("{\"published\":true}");
            db.enqueueRows(1);repository.rebind(result,replacement);
            assertThat(db.lastExecution().bindings()).containsExactly(replacement,task,session);
            assertThat(db.lastExecution().sql()).contains("session_id=? and response is null");
            db.enqueueRows(0);assertCode(()->repository.rebind(result,replacement),"SOURCE_WORKSPACE_CHANGED");
            db.enqueueRows(1);repository.complete(result,response);
            assertThat(db.lastExecution().bindings()).containsExactly(response.data(),task,session);
            assertThat(db.lastExecution().sql()).contains("session_id=? and response is null");
            db.enqueueRows(0);assertCode(()->repository.complete(result,response),"SOURCE_WORKSPACE_CHANGED");
            db.verifyComplete();
        }
    }

    @Test void checkpointLookupIsProjectScopedAndPreservesPublicationReceipt() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repository=new SourceAiResultRepository(db.dsl());
            var fields=new Field<?>[]{DSL.field("run_id",UUID.class),DSL.field("task_id",UUID.class),DSL.field("project_id",UUID.class),
                    DSL.field("actor_id",UUID.class),DSL.field("input_hash",String.class),DSL.field("session_id",UUID.class),
                    DSL.field("project_base_commit",String.class),DSL.field("snapshot_commit",String.class),DSL.field("source_tree_hash",String.class),
                    DSL.field("run_base_commit",String.class),DSL.field("run_result_commit",String.class),DSL.field("payload_path",String.class),
                    DSL.field("payload_sha256",String.class),DSL.field("response",JSONB.class)};
            db.enqueueResult(db.result(fields));assertThat(repository.find(project,task)).isEmpty();
            for(JSONB response:Arrays.asList(null,JSONB.valueOf("{\"published\":true}"))) {
                db.enqueueResult(db.result(fields,new Object[]{run,task,project,actor,"input",session,"base","snapshot","tree","run-base","run-result","payload","sha",response}));
                assertThat(repository.find(project,task)).contains(result(response));
                assertThat(db.lastExecution().bindings()).containsExactly(project,task);
                assertThat(db.lastExecution().sql()).contains("project_id=? and task_id=?");
            }
            db.verifyComplete();
        }
    }

    private AiMigrationInput input(UUID report,UUID source,Map<String,Object> identity) {
        return new AiMigrationInput(project,run,null,source,report,"context",null,identity);
    }
    private SourceAiResultRepository.Result result(JSONB response) {
        return new SourceAiResultRepository.Result(run,task,project,actor,"input",session,"base","snapshot","tree","run-base","run-result","payload","sha",response);
    }
    private void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable action,String code) {
        assertThatThrownBy(action).isInstanceOfSatisfying(ApiException.class,error->{
            assertThat(error.code()).isEqualTo(code);assertThat(error.status().value()).isEqualTo(409);
        });
    }
}
