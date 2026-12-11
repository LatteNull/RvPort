package cn.rvport.backend.source.validation;

import static org.assertj.core.api.Assertions.*;
import cn.rvport.backend.testfixture.JooqMockDatabase;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class ValidationRepositoryTests {
    final UUID project=UUID.randomUUID(),revision=UUID.randomUUID(),build=UUID.randomUUID(),task=UUID.randomUUID(),attempt=UUID.randomUUID();
    final ObjectMapper mapper=new ObjectMapper();
    ValidationSourceSnapshot snapshot() {
        return new ValidationSourceSnapshot(project,revision,"a".repeat(40),"b".repeat(40),"BASELINE",null,null,null,"c".repeat(64),
                ValidationSourceSnapshot.Mode.CURRENT,2,List.of());
    }
    static void exists(JooqMockDatabase db,boolean value) { db.enqueueResult(db.result(new Field<?>[]{DSL.field("exists",Boolean.class)},new Object[]{value})); }
    @Test void deploymentBindingAndArtifactLeasesAreScopedAndAttemptFenced() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new ValidationDeploymentRepository(db.dsl());UUID deployment=UUID.randomUUID();
            db.enqueueRows(1);repo.bind(deployment,build,"identity");
            assertThat(db.lastExecution().normalizedSql()).contains("b.task_id=d.task_id","b.source_revision_id=d.source_revision_id","b.environment_id=d.environment_id");
            db.enqueueRows(0);assertThatThrownBy(()->repo.bind(deployment,build,"bad")).hasMessageContaining("身份");
            exists(db,true);repo.requireBinding(deployment,build,"identity");
            assertThat(db.lastExecution().bindings()).containsExactly(deployment,build,"identity");
            exists(db,false);assertThatThrownBy(()->repo.requireBinding(deployment,build,"bad")).hasMessageContaining("身份");
            exists(db,false);repo.requireUnused(build);exists(db,true);assertThatThrownBy(()->repo.requireUnused(build)).hasMessageContaining("使用");
            db.enqueueRows(1);repo.acquire(build,task,attempt,60);
            assertThat(db.lastExecution().normalizedSql()).contains("expires_at<=now()","attempt_id=excluded.attempt_id");
            db.enqueueRows(0);assertThatThrownBy(()->repo.acquire(build,task,UUID.randomUUID(),60)).hasMessageContaining("使用");
            db.enqueueRows(1);repo.release(build,task,attempt);
            assertThat(db.lastExecution().bindings()).containsExactly(build,task,attempt);db.verifyComplete();
        }
    }
    @Test void buildReplayAndTestBatchKeepActorSourceAndOriginalRequest() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new ValidationBatchRepository(db.dsl(),mapper);var snapshot=snapshot();
            assertThat(repo.replay(project,task,null)).isEmpty();assertThat(db.executions()).isEmpty();
            db.enqueueRows(1);repo.create(build,task,"key","hash",snapshot);
            assertThat(db.lastExecution().bindings()).contains(project,task,"key","hash",revision,"CURRENT");
            var fields=new Field<?>[]{DSL.field("id",UUID.class),DSL.field("request_hash",String.class),DSL.field("snapshot",JSONB.class)};
            var json=JSONB.valueOf(mapper.writeValueAsString(snapshot));
            db.enqueueResult(db.result(fields,new Object[]{build,"hash",json}));
            assertThat(repo.replay(project,task,"key")).contains(new ValidationBatchRepository.Batch(build,"hash",snapshot));
            db.enqueueResult(db.result(fields));assertThat(repo.replay(project,task,"absent")).isEmpty();
            db.enqueueResult(db.result(fields,new Object[]{build,"hash",json}));assertThat(repo.matches(project,build,snapshot)).isTrue();
            db.enqueueResult(db.result(fields));assertThat(repo.matches(project,build,snapshot)).isFalse();
            db.enqueueResult(db.result(fields,new Object[]{build,"hash",JSONB.valueOf("{")}));
            assertThatThrownBy(()->repo.matches(project,build,snapshot)).hasMessageContaining("身份");
            db.enqueueResult(db.result(new Field<?>[]{DSL.field("id",UUID.class)},new Object[]{task}));assertThat(repo.runs(project,build)).containsExactly(task);
            assertThat(db.lastExecution().bindings()).containsExactly(project,build.toString());
            db.enqueueRows(1);exists(db,true);repo.bindTest(project,attempt,build,task);
            db.enqueueRows(0);exists(db,false);assertThatThrownBy(()->repo.bindTest(project,attempt,UUID.randomUUID(),task)).hasMessageContaining("批次");
            var requestFields=new Field<?>[]{DSL.field("task_id",UUID.class),DSL.field("request_hash",String.class),
                    DSL.field("project_id",UUID.class),DSL.field("actor_id",UUID.class)};
            db.enqueueResult(db.result(requestFields,new Object[]{task,"hash",project,attempt}));
            assertThat(repo.replayTest(project,build,attempt,"SOURCE","hash")).contains(task);
            assertThat(db.lastExecution().bindings()).containsExactly(build,"SOURCE");
            db.enqueueResult(db.result(requestFields));
            assertThat(repo.replayTest(project,build,attempt,"TARGET","hash")).isEmpty();
            for(int mismatch=0;mismatch<3;mismatch++) {
                db.enqueueResult(db.result(requestFields,new Object[]{task,mismatch==2?"other":"hash",
                        mismatch==0?UUID.randomUUID():project,mismatch==1?UUID.randomUUID():attempt}));
                assertThatThrownBy(()->repo.replayTest(project,build,attempt,"SOURCE","hash"))
                        .extracting("code").isEqualTo("TEST_BUILD_IDENTITY_MISMATCH");
            }
            db.enqueueRows(1);repo.registerTest(build,"SOURCE","hash",task);
            assertThat(db.lastExecution().bindings()).containsExactly(build,"SOURCE","hash",task);
            db.verifyComplete();
        }
    }
    @Test void verificationRepairLookupRequiresProjectTaskAndSuccessfulRun() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new ValidationSourceRepository(db.dsl());
            exists(db,true);assertThat(repo.verifyRepairMatches(project,build)).isTrue();
            assertThat(db.lastExecution().bindings()).containsExactly(project,build);
            assertThat(db.lastExecution().normalizedSql()).contains("v.project_id=s.project_id","v.task_id=s.task_id",
                    "verifyRunId","r.project_id=v.project_id","v.status='SUCCEEDED'","s.kind='VERIFY_REPAIR'");
            exists(db,false);assertThat(repo.verifyRepairMatches(project,build)).isFalse();db.verifyComplete();
        }
    }
    @Test void publicationQueryChecksSessionAndAiMappingWithoutDependingOnOuterTaskStatus() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new ValidationSourceRepository(db.dsl());
            Field<?>[] fields={DSL.field("id",UUID.class),DSL.field("state",String.class),DSL.field("kind",String.class),
                DSL.field("status",String.class),DSL.field("commit",String.class),DSL.field("tree",String.class),DSL.field("revision",UUID.class),
                DSL.field("run_id",UUID.class),DSL.field("result_version",Long.class),DSL.field("project_result_commit",String.class),
                DSL.field("source_tree_hash",String.class),DSL.field("run_matches",Boolean.class)};
            db.enqueueResult(db.result(fields,new Object[]{build,"COMPLETED","AI_REPAIR","PUBLISHED","commit","tree",revision,task,1L,"commit","tree",true}));
            assertThat(repo.publication(project,revision).orElseThrow().runMatches()).isTrue();
            assertThat(db.lastExecution().normalizedSql()).contains("r.task_id=s.task_id","migrationRunId","p.project_id=?").doesNotContain("r.status");
            db.enqueueResult(db.result(fields));assertThat(repo.publication(project,revision)).isEmpty();db.verifyComplete();
        }
    }
}
