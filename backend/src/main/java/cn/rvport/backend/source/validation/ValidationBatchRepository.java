package cn.rvport.backend.source.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.springframework.stereotype.Repository;

@Repository
public class ValidationBatchRepository {
    private final DSLContext dsl;
    private final ObjectMapper mapper;
    public ValidationBatchRepository(DSLContext dsl,ObjectMapper mapper) { this.dsl=dsl;this.mapper=mapper; }
    public record Batch(UUID id,String requestHash,ValidationSourceSnapshot snapshot) { }
    public Optional<Batch> replay(UUID project,UUID actor,String key) {
        if(key==null) return Optional.empty();
        return dsl.fetchOptional("select * from validation_build_batches where project_id=? and actor_id=? and idempotency_key=?",
                project,actor,key).map(r->new Batch(r.get("id",UUID.class),r.get("request_hash",String.class),decode(r.get("snapshot",JSONB.class))));
    }
    public void create(UUID id,UUID actor,String key,String requestHash,ValidationSourceSnapshot snapshot) {
        dsl.execute("""
                insert into validation_build_batches(id,project_id,actor_id,idempotency_key,request_hash,
                  source_revision_id,source_identity,selection_mode,snapshot) values(?,?,?,?,?,?,?,?,?::jsonb)
                """,id,snapshot.projectId(),actor,key,requestHash,snapshot.sourceRevisionId(),snapshot.sourceIdentity(),
                snapshot.mode().name(),encode(snapshot));
    }
    public List<UUID> runs(UUID project,UUID batch) {
        return dsl.fetch("""
                select b.id from build_runs b join tasks t on t.id=b.task_id
                where b.project_id=? and t.input_snapshot->>'buildBatchId'=? order by b.id
                """,project,batch.toString()).getValues("id",UUID.class);
    }
    public boolean matches(UUID project,UUID batch,ValidationSourceSnapshot snapshot) {
        return dsl.fetchOptional("select snapshot from validation_build_batches where project_id=? and id=?",project,batch)
                .map(r->decode(r.get("snapshot",JSONB.class)).equals(snapshot)).orElse(false);
    }
    public void bindTest(UUID project,UUID testBatch,UUID buildBatch,UUID actor) {
        dsl.execute("insert into validation_test_batches(id,project_id,build_batch_id,actor_id) values(?,?,?,?) on conflict(id) do nothing",
                testBatch,project,buildBatch,actor);
        if(!Boolean.TRUE.equals(dsl.fetchOne("""
                select exists(select 1 from validation_test_batches where id=? and project_id=? and build_batch_id=? and actor_id=?)
                """,testBatch,project,buildBatch,actor).get(0,Boolean.class)))
            throw ValidationSourceErrors.error("TEST_BUILD_IDENTITY_MISMATCH","测试与构建身份或批次不一致","Test identity or batch does not match the build");
    }
    public Optional<UUID> replayTest(UUID project, UUID batch, UUID actor, String role, String hash) {
        return dsl.fetchOptional("""
                select r.task_id,r.request_hash,b.project_id,b.actor_id from validation_test_requests r
                join validation_test_batches b on b.id=r.test_batch_id where b.id=? and r.role=?
                """, batch, role).map(r -> {
            if (!project.equals(r.get("project_id",UUID.class)) || !actor.equals(r.get("actor_id",UUID.class))
                    || !hash.equals(r.get("request_hash",String.class)))
                throw ValidationSourceErrors.error("TEST_BUILD_IDENTITY_MISMATCH", "测试批次角色已绑定不同请求或操作者",
                        "The test batch role is bound to a different request or actor");
            return r.get("task_id",UUID.class);
        });
    }
    public void registerTest(UUID batch, String role, String hash, UUID task) {
        dsl.execute("insert into validation_test_requests(test_batch_id,role,request_hash,task_id) values(?,?,?,?)",batch,role,hash,task);
    }
    private JSONB encode(ValidationSourceSnapshot snapshot) {
        try { return JSONB.valueOf(mapper.writeValueAsString(snapshot)); }
        catch(java.io.IOException e) { throw new IllegalStateException("Cannot serialize validation snapshot",e); }
    }
    private ValidationSourceSnapshot decode(JSONB json) {
        try { return mapper.readValue(json.data(),ValidationSourceSnapshot.class); }
        catch(java.io.IOException|IllegalArgumentException e) { throw ValidationSourceErrors.unavailable(); }
    }
}
