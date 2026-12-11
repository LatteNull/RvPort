package cn.rvport.backend.source.validation;

import java.util.UUID;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

@Repository
public class ValidationDeploymentRepository {
    private final DSLContext dsl;
    public ValidationDeploymentRepository(DSLContext dsl) { this.dsl=dsl; }
    public void bind(UUID deployment,UUID build,String identity) {
        if(dsl.execute("""
                update source_deploy_runs d set validation_build_run_id=b.id,validation_source_identity=?
                from build_runs b where d.id=? and b.id=? and b.task_id=d.task_id and b.project_id=d.project_id
                and b.source_revision_id=d.source_revision_id and b.environment_id=d.environment_id
                and (d.validation_build_run_id is null or (d.validation_build_run_id=b.id and d.validation_source_identity=?))
                """,identity,deployment,build,identity)!=1) throw ValidationSourceErrors.unavailable();
    }
    public void requireBinding(UUID deployment,UUID build,String identity) {
        if(!Boolean.TRUE.equals(dsl.fetchOne("""
                select exists(select 1 from source_deploy_runs where id=? and validation_build_run_id=? and validation_source_identity=?)
                """,deployment,build,identity).get(0,Boolean.class))) throw ValidationSourceErrors.unavailable();
    }
    public void requireUnused(UUID build) {
        if(Boolean.TRUE.equals(dsl.fetchOne("select exists(select 1 from validation_artifact_leases where build_run_id=? and expires_at>now())",build)
                .get(0,Boolean.class))) throw inUse();
    }
    public void acquire(UUID build,UUID task,UUID attempt,long seconds) {
        if(dsl.execute("""
                insert into validation_artifact_leases(build_run_id,task_id,attempt_id,expires_at)
                values(?,?,?,now()+make_interval(secs=>?)) on conflict(build_run_id) do update
                set task_id=excluded.task_id,attempt_id=excluded.attempt_id,expires_at=excluded.expires_at
                where validation_artifact_leases.expires_at<=now()
                or (validation_artifact_leases.task_id=excluded.task_id and validation_artifact_leases.attempt_id=excluded.attempt_id)
                """,build,task,attempt,seconds)!=1) throw inUse();
    }
    public void release(UUID build,UUID task,UUID attempt) {
        dsl.execute("delete from validation_artifact_leases where build_run_id=? and task_id=? and attempt_id=?",build,task,attempt);
    }
    private static cn.rvport.backend.common.error.ApiException inUse() {
        return ValidationSourceErrors.error("VALIDATION_ARTIFACT_IN_USE","构建产物正在使用，请稍后重试","Build artifacts are in use; retry later");
    }
}
