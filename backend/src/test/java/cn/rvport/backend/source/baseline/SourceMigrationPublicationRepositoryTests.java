package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static cn.rvport.backend.source.baseline.SourceWorkspaceTests.*;
import cn.rvport.backend.testfixture.JooqMockDatabase;
import java.time.OffsetDateTime;
import java.util.*;
import org.jooq.Field;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class SourceMigrationPublicationRepositoryTests {
    final UUID run=UUID.randomUUID(),operation=UUID.randomUUID();
    final String runBase="c".repeat(40),runResult="d".repeat(40),tree="e".repeat(40);
    @Test void registersOnlyOwnedPublishedFactsAndKeepsBothGitIdentities() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourceMigrationPublicationRepository(db.dsl());empty(db);row(db);
            var created=repo.register(PROJECT,run,operation,A,B,runBase,runResult,tree,1);
            assertThat(created.projectResultCommit()).isEqualTo(B);assertThat(created.runResultCommit()).isEqualTo(runResult);
            assertThat(created.resultVersion()).isEqualTo(1);assertThat(created.artifactVersion()).isEqualTo(1);
            assertThat(db.lastExecution().sql()).contains("s.task_id=r.task_id","r.project_id=?","s.expected_head=?","s.status='PUBLISHED'","c.tree_sha=?","p.response->>'sourceRevisionId'");
            assertThat(db.lastExecution().bindings()).containsExactly(A,B,runBase,runResult,tree,1L,B,tree,PROJECT,run,operation,A);
            row(db);assertThat(repo.latest(PROJECT,run)).contains(created);assertThat(db.lastExecution().bindings()).containsExactly(PROJECT,run);
            row(db);assertThat(repo.history(PROJECT,run)).containsExactly(created);
            row(db);assertThat(repo.register(PROJECT,run,operation,A,B,runBase,runResult,tree,1)).isEqualTo(created);
            db.verifyComplete();
        }
    }
    @Test void conflictsRejectIdentitySubstitutionAndMissingPublishedOperation() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourceMigrationPublicationRepository(db.dsl());
            for(int field=0;field<7;field++) {
                row(db);final int changed=field;
                assertThatThrownBy(()->repo.register(PROJECT,changed==0?UUID.randomUUID():run,operation,changed==1?B:A,
                        changed==2?A:B,changed==3?A:runBase,changed==4?A:runResult,changed==5?A:tree,changed==6?2:1))
                        .extracting("code").isEqualTo("SOURCE_IDEMPOTENCY_CONFLICT");
            }
            empty(db);empty(db);assertThatThrownBy(()->repo.register(PROJECT,run,operation,A,B,runBase,runResult,tree,1))
                    .extracting("code").isEqualTo("SOURCE_MIGRATION_PUBLICATION_INVALID");
            assertThatThrownBy(()->repo.register(PROJECT,run,operation,A,B,runBase,runResult,tree,0))
                    .extracting("code").isEqualTo("SOURCE_MIGRATION_PUBLICATION_INVALID");
            assertThatThrownBy(()->repo.register(PROJECT,run,operation,"HEAD",B,runBase,runResult,tree,1))
                    .extracting("code").isEqualTo("SOURCE_REQUEST_INVALID");
            db.verifyComplete();
        }
    }
    private void empty(JooqMockDatabase db) {db.enqueueResult(db.result(new Field<?>[]{DSL.field("run_id",UUID.class)}));}
    private void row(JooqMockDatabase db) {
        db.enqueueResult(db.result(new Field<?>[]{DSL.field("run_id",UUID.class),DSL.field("result_version",Long.class),DSL.field("project_id",UUID.class),
                DSL.field("operation_id",UUID.class),DSL.field("project_base_commit",String.class),DSL.field("project_result_commit",String.class),
                DSL.field("run_base_commit",String.class),DSL.field("run_result_commit",String.class),DSL.field("source_tree_hash",String.class),
                DSL.field("artifact_version",Long.class),DSL.field("created_at",OffsetDateTime.class)},
                new Object[]{run,1L,PROJECT,operation,A,B,runBase,runResult,tree,1L,OffsetDateTime.parse("2026-11-30T10:00:00Z")}));
    }
}
