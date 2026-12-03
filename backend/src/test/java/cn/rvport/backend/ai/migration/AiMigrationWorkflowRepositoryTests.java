package cn.rvport.backend.ai.migration;

import static org.assertj.core.api.Assertions.*;
import cn.rvport.backend.testfixture.JooqMockDatabase;
import java.util.UUID;
import org.jooq.impl.DSL;
import org.jooq.tools.jdbc.MockResult;
import org.junit.jupiter.api.Test;

class AiMigrationWorkflowRepositoryTests {
    @Test void currentQueryMatchesAllFrozenIdentityAndNeverSelectsPayload() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var field=DSL.field("status",String.class);
            var rows=db.dsl().newResult(field);rows.add(db.dsl().newRecord(field).value1("SUCCEEDED"));db.enqueue(new MockResult(1,rows));
            var project=UUID.randomUUID();var report=new AiMigrationReportSource.CurrentReport(UUID.randomUUID(),"context",4,8,9);
            var repo=new AiMigrationWorkflowRepository(db.dsl());
            assertThat(repo.current(project,report)).contains("SUCCEEDED");
            assertThat(db.lastExecution().bindings()).containsExactly(project,report.reportId(),"context","8","9");
            assertThat(db.lastExecution().sql()).contains("w.state='READY'","r.source_revision_id=w.baseline_revision_id",
                    "'baselineCommit'=w.baseline_commit","'headCommit'=w.head_commit","'baselineGeneration'=w.baseline_generation::text",
                    "'reportReviewRevision'=?","'reportMigrationProjectionVersion'=?","order by r.created_at desc,r.id desc limit 1")
                    .doesNotContain("r.summary","snapshot_json","payload","diff");
            db.enqueue(new MockResult(0,db.dsl().newResult(field)));
            assertThat(repo.current(project,report)).isEmpty();db.verifyComplete();
        }
    }
    @Test void ownEditingRequiresFencedAttemptAndPreservedReportInput() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var field=DSL.field("one",Integer.class);var row=db.dsl().newResult(field);
            row.add(db.dsl().newRecord(field).value1(1));db.enqueue(new MockResult(1,row));
            var repo=new AiMigrationWorkflowRepository(db.dsl());var project=UUID.randomUUID();
            var report=new AiMigrationReportSource.CurrentReport(UUID.randomUUID(),"context",4,8,9);
            assertThat(repo.ownEditing(project,report)).isTrue();
            assertThat(db.lastExecution().bindings()).containsExactly(project,report.reportId(),"context");
            assertThat(db.lastExecution().sql()).contains("h.id=s.attempt_id","h.status='ACTIVE'","s.expires_at>now()",
                    "s.lease_generation=w.lease_generation","s.expected_version=w.version","s.actor_id=t.created_by",
                    "rr.publish_state='CURRENT'","d.review_revision::text","d.migration_projection_version::text");
            db.enqueue(new MockResult(0,db.dsl().newResult(field)));assertThat(repo.ownEditing(project,report)).isFalse();db.verifyComplete();
        }
    }
    @Test void historicalIdentityPresenceIsExplicitAndProjectScoped() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new AiMigrationWorkflowRepository(db.dsl());var project=UUID.randomUUID();var field=DSL.field("known",Boolean.class);
            for(boolean known:new boolean[]{true,false}) {
                var rows=db.dsl().newResult(field);rows.add(db.dsl().newRecord(field).value1(known));db.enqueue(new MockResult(1,rows));
                assertThat(repo.latestIdentityKnown(project)).contains(known);
                assertThat(db.lastExecution().bindings()).containsExactly(project);
            }
            db.enqueue(new MockResult(0,db.dsl().newResult(field)));assertThat(repo.latestIdentityKnown(project)).isEmpty();db.verifyComplete();
        }
    }
}
