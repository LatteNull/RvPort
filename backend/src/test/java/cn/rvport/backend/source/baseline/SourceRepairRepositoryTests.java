package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static cn.rvport.backend.source.baseline.SourceWorkspaceTests.*;
import cn.rvport.backend.testfixture.JooqMockDatabase;
import java.time.OffsetDateTime;
import java.util.*;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class SourceRepairRepositoryTests {
    @Test void terminalLookupIsScopedAndDoesNotQueryManualSessions() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourceRepairRepository(db.dsl());assertThat(repo.taskTerminal(PROJECT,null)).isFalse();
            assertThat(db.executions()).isEmpty();UUID task=UUID.randomUUID();
            for(boolean terminal:new boolean[]{true,false}) {
                db.enqueueResult(db.result(new Field<?>[]{DSL.field("exists",Boolean.class)},new Object[]{terminal}));
                assertThat(repo.taskTerminal(PROJECT,task)).isEqualTo(terminal);
                assertThat(db.lastExecution().sql()).contains("project_id=?","'CANCELLED'","'TIMEOUT'").doesNotContain("'RUNNING'","'QUEUED'");
                assertThat(db.lastExecution().bindings()).contains(task,PROJECT);
            }
            db.verifyComplete();
        }
    }
    @Test void persistsAndLoadsOnlyScopedSessions() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourceRepairRepository(db.dsl());var session=fixture();
            var identity=JSONB.valueOf("{\"reportId\":\"fixed\"}");
            db.enqueueRows(1);repo.insert(session,identity);
            assertThat(db.lastExecution().bindings()).containsExactly(session.id(),PROJECT,PROJECT,null,null,"MANUAL_REPAIR",A,
                    3L,2L,"ACTIVE",timestamp(session.expiresAt()),"private",identity.data());
            enqueue(db,session);assertThat(repo.find(PROJECT,session.id())).contains(session);
            assertThat(db.lastExecution().bindings()).containsExactly(PROJECT,session.id());
            enqueue(db,session);assertThat(repo.active(PROJECT)).contains(session);
            assertThat(db.lastExecution().sql()).contains("'ACTIVE','PUBLISHING','RECOVERY_REQUIRED'");
            UUID task=UUID.randomUUID(),attempt=UUID.randomUUID();
            enqueue(db,session);assertThat(repo.activeTask(task,attempt)).contains(session);
            assertThat(db.lastExecution().bindings()).containsExactly(task,attempt);
            assertThat(db.lastExecution().sql()).contains("attempt_id=?","status='ACTIVE'");
            enqueue(db,session);assertThat(repo.expired(session.expiresAt(),10)).containsExactly(session);
            assertThat(db.lastExecution().sql()).contains("t.id=s.task_id","t.project_id=s.project_id","'CANCELLED'");
            assertThat(db.lastExecution().bindings()).containsExactly(timestamp(session.expiresAt()),10);
            db.enqueueResult(db.result(new Field<?>[]{DSL.field("id",UUID.class)}));assertThat(repo.find(PROJECT,session.id())).isEmpty();
            db.verifyComplete();
        }
    }
    @Test void leaseRefreshAndTransitionsAreFencedAndBounded() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourceRepairRepository(db.dsl());var session=fixture();var now=session.expiresAt().minusMinutes(1);
            for(int affected:new int[]{0,1}) {
                db.enqueueRows(affected);assertThat(repo.heartbeat(session,now,now.plusMinutes(5))).isEqualTo(affected==1);
                assertThat(db.lastExecution().sql()).contains("expires_at>?","attempt_id is not distinct from ?");
                assertThat(db.lastExecution().bindings()).containsExactly(timestamp(now.plusMinutes(5)),PROJECT,session.id(),2L,timestamp(now),null);
                db.enqueueRows(affected);assertThat(repo.transition(session,SourceRepairSession.Status.ABORTED)).isEqualTo(affected==1);
                assertThat(db.lastExecution().bindings()).containsExactly("ABORTED",PROJECT,session.id(),"ACTIVE",2L);
            }
            assertThatThrownBy(()->repo.heartbeat(session,now,now)).hasMessage("SOURCE_LEASE_EXPIRY_INVALID");
            for(int limit:new int[]{0,101}) assertThatThrownBy(()->repo.expired(now,limit)).hasMessage("SOURCE_RECOVERY_LIMIT_INVALID");
            db.verifyComplete();
        }
    }
    private SourceRepairSession fixture() {
        return new SourceRepairSession(UUID.randomUUID(),PROJECT,PROJECT,null,null,SourceRepairSession.Kind.MANUAL_REPAIR,A,3,2,
                SourceRepairSession.Status.ACTIVE,OffsetDateTime.parse("2026-11-30T10:00:00Z"),"private");
    }
    private String timestamp(OffsetDateTime time) { return time.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssxxx")); }
    private void enqueue(JooqMockDatabase db,SourceRepairSession s) {
        db.enqueueResult(db.result(new Field<?>[]{DSL.field("id",UUID.class),DSL.field("project_id",UUID.class),DSL.field("actor_id",UUID.class),
                DSL.field("task_id",UUID.class),DSL.field("attempt_id",UUID.class),DSL.field("kind",String.class),DSL.field("expected_head",String.class),
                DSL.field("expected_version",Long.class),DSL.field("lease_generation",Long.class),DSL.field("status",String.class),
                DSL.field("expires_at",OffsetDateTime.class),DSL.field("candidate_path",String.class)},
                new Object[]{s.id(),s.projectId(),s.actorId(),s.taskId(),s.attemptId(),s.kind().name(),s.expectedHead(),s.expectedVersion(),s.leaseGeneration(),
                        s.status().name(),s.expiresAt(),s.candidatePath()}));
    }
}
