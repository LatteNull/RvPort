package cn.rvport.backend.source.baseline;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.jooq.Record;
import org.springframework.stereotype.Repository;

/** 所有生命周期写入由持有项目锁的短事务调用；过期租约不能心跳复活。 */
@Repository
public class SourceRepairRepository {
    private final DSLContext dsl;
    public SourceRepairRepository(DSLContext dsl) { this.dsl = dsl; }

    public Optional<SourceRepairSession> find(UUID project, UUID session) {
        return dsl.fetchOptional("select * from source_repair_sessions where project_id=? and id=?", project, session).map(this::session);
    }

    public Optional<SourceRepairSession> active(UUID project) {
        return dsl.fetchOptional("""
                select * from source_repair_sessions where project_id=?
                and status in ('ACTIVE','PUBLISHING','RECOVERY_REQUIRED')
                """, project).map(this::session);
    }

    public Optional<SourceRepairSession> activeTask(UUID task,UUID attempt) {
        return dsl.fetchOptional("select * from source_repair_sessions where task_id=? and attempt_id=? and status='ACTIVE'",
                task,attempt).map(this::session);
    }

    public void insert(SourceRepairSession session, JSONB inputIdentity) {
        dsl.execute("""
                insert into source_repair_sessions(id,project_id,actor_id,task_id,attempt_id,kind,expected_head,
                    expected_version,lease_generation,status,expires_at,candidate_path,input_identity)
                values(?,?,?,?,?,?,?,?,?,?,?::timestamptz,?,?::jsonb)
                """,session.id(),session.projectId(),session.actorId(),session.taskId(),session.attemptId(),session.kind().name(),
                session.expectedHead(),session.expectedVersion(),session.leaseGeneration(),session.status().name(),
                session.expiresAt(),session.candidatePath(),inputIdentity);
    }

    public boolean heartbeat(SourceRepairSession expected, OffsetDateTime now, OffsetDateTime expires) {
        if (!expires.isAfter(now)) throw new IllegalArgumentException("SOURCE_LEASE_EXPIRY_INVALID");
        return dsl.execute("""
                update source_repair_sessions set expires_at=?::timestamptz,updated_at=now()
                where project_id=? and id=? and lease_generation=? and status='ACTIVE' and expires_at>?::timestamptz
                and attempt_id is not distinct from ?::uuid
                """,expires,expected.projectId(),expected.id(),expected.leaseGeneration(),now,expected.attemptId())==1;
    }

    public boolean transition(SourceRepairSession expected, SourceRepairSession.Status next) {
        return dsl.execute("""
                update source_repair_sessions set status=?,updated_at=now()
                where project_id=? and id=? and status=? and lease_generation=?
                """,next.name(),expected.projectId(),expected.id(),expected.status().name(),expected.leaseGeneration())==1;
    }

    public List<SourceRepairSession> expired(OffsetDateTime now, int limit) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("SOURCE_RECOVERY_LIMIT_INVALID");
        return dsl.fetch("""
                select * from source_repair_sessions s where status='ACTIVE' and (expires_at<=?::timestamptz
                    or exists(select 1 from tasks t where t.id=s.task_id and t.project_id=s.project_id
                        and t.status in ('SUCCEEDED','FAILED','CANCELLED','TIMEOUT')))
                order by expires_at,id limit ?
                """,now,limit).map(this::session);
    }

    public boolean taskTerminal(UUID project, UUID task) {
        if (task == null) return false;
        return dsl.fetchExists(dsl.selectOne().from("tasks")
                .where("id=? and project_id=? and status in ('SUCCEEDED','FAILED','CANCELLED','TIMEOUT')",task,project));
    }

    private SourceRepairSession session(Record row) {
        return new SourceRepairSession(row.get("id",UUID.class),row.get("project_id",UUID.class),row.get("actor_id",UUID.class),
                row.get("task_id",UUID.class),row.get("attempt_id",UUID.class),SourceRepairSession.Kind.valueOf(row.get("kind",String.class)),
                row.get("expected_head",String.class),row.get("expected_version",Long.class),row.get("lease_generation",Long.class),
                SourceRepairSession.Status.valueOf(row.get("status",String.class)),row.get("expires_at",OffsetDateTime.class),row.get("candidate_path",String.class));
    }
}
