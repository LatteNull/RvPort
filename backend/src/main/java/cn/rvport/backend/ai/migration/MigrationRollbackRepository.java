package cn.rvport.backend.ai.migration;

import java.util.*;
import org.jooq.*;
import org.springframework.stereotype.Repository;

@Repository
public class MigrationRollbackRepository {
    private final DSLContext dsl;
    public MigrationRollbackRepository(DSLContext dsl) {this.dsl=dsl;}
    public record Operation(UUID id,UUID runId,UUID projectId,UUID actorId,UUID sessionId,String key,String hash,
            String target,String targetCommit,String priorHead,String marker,long viewVersion,long effectiveVersion,
            String state,JSONB publication,JSONB response,String reason) { }
    public Optional<Operation> find(UUID run,UUID actor,String key) {
        return dsl.fetchOptional("select * from migration_rollback_operations where run_id=? and actor_id=? and idempotency_key=?",run,actor,key).map(this::map);
    }
    public Operation get(UUID id) {return dsl.fetchOptional("select * from migration_rollback_operations where id=?",id).map(this::map).orElseThrow();}
    public List<Operation> pending() {return dsl.fetch("select * from migration_rollback_operations where state in ('PREPARING','PREPARED','PUBLISHED') order by created_at limit 50").map(this::map);}
    public boolean active(UUID run) {return Boolean.TRUE.equals(dsl.fetchOne("select exists(select 1 from migration_rollback_operations where run_id=? and state in ('PREPARING','PREPARED','PUBLISHED'))",run).get(0,Boolean.class));}
    public void requireTerminal(UUID run) {
        if(!Boolean.TRUE.equals(dsl.fetchOne("""
                select exists(select 1 from ai_migration_runs r join tasks t on t.id=r.task_id where r.id=?
                    and r.status in ('SUCCEEDED','FAILED','CANCELLED','TIMEOUT') and t.status in ('SUCCEEDED','FAILED','CANCELLED','TIMEOUT'))
                """,run).get(0,Boolean.class)))throw cn.rvport.backend.source.baseline.SourceWorkspace.conflict("AI_MIGRATION_RUN_ACTIVE");
    }
    public long nextVersion(UUID run) {return dsl.fetchOne("select greatest(coalesce(max(run_view_version),1),1)+1 from migration_rollback_operations where run_id=?",run).get(0,Long.class);}
    public void insert(Operation op) {
        dsl.execute("""
                insert into migration_rollback_operations(id,run_id,project_id,actor_id,session_id,idempotency_key,request_hash,
                    target,target_commit,prior_run_head,run_view_version,effective_publication_version,state)
                values(?,?,?,?,?,?,?,?,?,?,?,?,'PREPARING')
                """,op.id(),op.runId(),op.projectId(),op.actorId(),op.sessionId(),op.key(),op.hash(),op.target(),op.targetCommit(),op.priorHead(),op.viewVersion(),op.effectiveVersion());
    }
    public void prepared(Operation op,String marker) {
        if(dsl.execute("update migration_rollback_operations set marker_commit=?,state='PREPARED',updated_at=now() where id=? and state='PREPARING'",marker,op.id())!=1)
            throw cn.rvport.backend.source.baseline.SourceWorkspace.conflict("SOURCE_WORKSPACE_CHANGED");
    }
    public void published(Operation op,JSONB publication,long version) {
        if(dsl.execute("update migration_rollback_operations set publication=?::jsonb,effective_publication_version=?,state='PUBLISHED',updated_at=now() where id=? and state='PREPARED'",publication,version,op.id())!=1)
            throw cn.rvport.backend.source.baseline.SourceWorkspace.conflict("SOURCE_WORKSPACE_CHANGED");
    }
    public void complete(Operation op,JSONB response,JSONB summary) {
        if(dsl.execute("update migration_rollback_operations set response=?::jsonb,state='COMPLETED',reason_code=null,updated_at=now() where id=? and state='PUBLISHED'",response,op.id())!=1)
            throw cn.rvport.backend.source.baseline.SourceWorkspace.conflict("SOURCE_WORKSPACE_CHANGED");
        dsl.execute("update ai_migration_runs set summary=coalesce(summary,'{}'::jsonb) || ?::jsonb where id=?",summary,op.runId());
    }
    public void diagnostic(UUID id,String code) {dsl.execute("update migration_rollback_operations set reason_code=?,updated_at=now() where id=? and state<>'COMPLETED'",code,id);}
    public void fail(UUID id,String code) {dsl.execute("update migration_rollback_operations set state='FAILED',reason_code=?,updated_at=now() where id=? and state in ('PREPARING','PREPARED')",code,id);}
    private Operation map(org.jooq.Record row) {
        return new Operation(row.get("id",UUID.class),row.get("run_id",UUID.class),row.get("project_id",UUID.class),row.get("actor_id",UUID.class),
                row.get("session_id",UUID.class),row.get("idempotency_key",String.class),row.get("request_hash",String.class),row.get("target",String.class),
                row.get("target_commit",String.class),row.get("prior_run_head",String.class),row.get("marker_commit",String.class),row.get("run_view_version",Long.class),
                row.get("effective_publication_version",Long.class),row.get("state",String.class),row.get("publication",JSONB.class),row.get("response",JSONB.class),row.get("reason_code",String.class));
    }
}
