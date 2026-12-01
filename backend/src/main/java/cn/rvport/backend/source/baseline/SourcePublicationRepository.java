package cn.rvport.backend.source.baseline;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.jooq.Record;
import org.springframework.stereotype.Repository;

/** Git IO 前登记操作身份；已登记提交的重试只能完成 ref/事件恢复，不重新运行模型。 */
@Repository
public class SourcePublicationRepository {
    public enum State { PREPARING, REGISTERED, COMPLETED, ABORTED, RECOVERY_REQUIRED }
    public record Operation(UUID id,UUID projectId,UUID sessionId,String key,String requestHash,State state,JSONB prepared,JSONB response,String reasonCode) { }
    private final DSLContext dsl;
    public SourcePublicationRepository(DSLContext dsl) { this.dsl=dsl; }

    public Optional<Operation> find(UUID project,UUID session,String key) {
        return dsl.fetchOptional("select * from source_publication_operations where project_id=? and session_id=? and operation_key=?",project,session,key).map(this::operation);
    }
    public Optional<Operation> find(UUID project,UUID id) {
        return dsl.fetchOptional("select * from source_publication_operations where project_id=? and id=?",project,id).map(this::operation);
    }
    public Optional<Operation> findImport(UUID project,UUID actor,String key) {
        return dsl.fetchOptional("""
                select p.* from source_publication_operations p join source_repair_sessions s
                on s.project_id=p.project_id and s.id=p.session_id
                where p.project_id=? and p.operation_key=? and s.actor_id=? and s.kind='IMPORT'
                and p.state in ('REGISTERED','COMPLETED','RECOVERY_REQUIRED')
                """,project,key,actor).map(this::operation);
    }
    public void begin(Operation operation) {
        if(operation.state()!=State.PREPARING || operation.response()!=null) throw new IllegalArgumentException("SOURCE_PUBLICATION_STATE_INVALID");
        SourceOperationRepository.validateKey(operation.key());
        dsl.execute("""
                insert into source_publication_operations(id,project_id,session_id,operation_key,request_hash,state,prepared)
                values(?,?,?,?,?,'PREPARING',?::jsonb)
                """,operation.id(),operation.projectId(),operation.sessionId(),operation.key(),operation.requestHash(),operation.prepared());
    }
    public boolean prepared(Operation expected,JSONB prepared) {
        return dsl.execute("""
                update source_publication_operations set prepared=?::jsonb,updated_at=now()
                where project_id=? and id=? and state='PREPARING' and request_hash=?
                """,prepared,expected.projectId(),expected.id(),expected.requestHash())==1;
    }
    public boolean transition(Operation expected,State next,JSONB response,String reason) {
        return dsl.execute("""
                update source_publication_operations set state=?,response=coalesce(?::jsonb,response),reason_code=?,updated_at=now()
                where project_id=? and id=? and state=? and request_hash=?
                """,next.name(),response,reason,expected.projectId(),expected.id(),expected.state().name(),expected.requestHash())==1;
    }
    public List<Operation> recoverable(int limit) {
        if(limit<1 || limit>100) throw new IllegalArgumentException("SOURCE_RECOVERY_LIMIT_INVALID");
        return dsl.fetch("""
                select * from source_publication_operations where state in ('PREPARING','REGISTERED','RECOVERY_REQUIRED')
                order by updated_at,id limit ?
                """,limit).map(this::operation);
    }
    private Operation operation(Record row) {
        return new Operation(row.get("id",UUID.class),row.get("project_id",UUID.class),row.get("session_id",UUID.class),
                row.get("operation_key",String.class),row.get("request_hash",String.class),State.valueOf(row.get("state",String.class)),
                row.get("prepared",JSONB.class),row.get("response",JSONB.class),row.get("reason_code",String.class));
    }
}
