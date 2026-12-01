package cn.rvport.backend.source.baseline;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.springframework.stereotype.Repository;

/** 运行级 Git 与项目级 Git 的不可变发布映射；只能关联本运行已登记的发布事实。 */
@Repository
public class SourceMigrationPublicationRepository {
    private final DSLContext dsl;
    public SourceMigrationPublicationRepository(DSLContext dsl) {this.dsl=dsl;}

    public record Publication(UUID runId,long resultVersion,UUID projectId,UUID operationId,String projectBaseCommit,
            String projectResultCommit,String runBaseCommit,String runResultCommit,String sourceTreeHash,long artifactVersion,
            OffsetDateTime createdAt) { }

    public Optional<Publication> operation(UUID project,UUID operation) {
        return dsl.fetchOptional("select * from source_migration_publications where project_id=? and operation_id=?",project,operation).map(this::map);
    }

    public Optional<Publication> latest(UUID project,UUID run) {
        return dsl.fetchOptional("select * from source_migration_publications where project_id=? and run_id=? order by result_version desc limit 1",
                project,run).map(this::map);
    }

    public List<Publication> history(UUID project,UUID run) {
        return dsl.fetch("select * from source_migration_publications where project_id=? and run_id=? order by result_version",
                project,run).map(this::map);
    }

    /** 调用者持有项目锁；insert-select 防止把其他任务/项目/未登记对象绑定为成功结果。 */
    public Publication register(UUID project,UUID run,UUID operation,String projectBase,String projectResult,
            String runBase,String runResult,String sourceTree,long artifactVersion) {
        for(String hash:List.of(projectBase,projectResult,runBase,runResult,sourceTree))SourceWorkspace.requireCommit(hash);
        if(artifactVersion<1)throw SourceWorkspace.conflict("SOURCE_MIGRATION_PUBLICATION_INVALID");
        var old=operation(project,operation).orElse(null);
        if(old!=null) {
            if(!old.runId().equals(run) || !old.projectBaseCommit().equals(projectBase) || !old.projectResultCommit().equals(projectResult)
                    || !old.runBaseCommit().equals(runBase) || !old.runResultCommit().equals(runResult)
                    || !old.sourceTreeHash().equals(sourceTree) || old.artifactVersion()!=artifactVersion)
                throw SourceWorkspace.conflict("SOURCE_IDEMPOTENCY_CONFLICT");
            return old;
        }
        var row=dsl.fetchOptional("""
                insert into source_migration_publications(run_id,result_version,project_id,operation_id,project_base_commit,
                    project_result_commit,run_base_commit,run_result_commit,source_tree_hash,artifact_version)
                select r.id,(select coalesce(max(result_version),0)+1 from source_migration_publications where run_id=r.id),
                    r.project_id,p.id,?,?,?,?,?,?
                from ai_migration_runs r join source_repair_sessions s on s.project_id=r.project_id
                join source_publication_operations p on p.project_id=s.project_id and p.session_id=s.id
                join source_commit_records c on c.project_id=r.project_id and c.commit_sha=? and c.tree_sha=?
                where r.project_id=? and r.id=? and p.id=? and s.expected_head=?
                    and ((s.kind='AI_REPAIR' and s.task_id=r.task_id)
                        or (s.kind='AI_REVERT' and s.input_identity->>'migrationRunId'=r.id::text))
                    and s.status='PUBLISHED' and p.state in ('REGISTERED','COMPLETED','RECOVERY_REQUIRED')
                    and p.response->>'commit'=c.commit_sha and p.response->>'sourceRevisionId'=c.revision_id::text
                returning *
                """,projectBase,projectResult,runBase,runResult,sourceTree,artifactVersion,
                projectResult,sourceTree,project,run,operation,projectBase).orElseThrow(()->SourceWorkspace.conflict("SOURCE_MIGRATION_PUBLICATION_INVALID"));
        return map(row);
    }

    private Publication map(Record row) {
        return new Publication(row.get("run_id",UUID.class),row.get("result_version",Long.class),row.get("project_id",UUID.class),
                row.get("operation_id",UUID.class),row.get("project_base_commit",String.class),row.get("project_result_commit",String.class),
                row.get("run_base_commit",String.class),row.get("run_result_commit",String.class),row.get("source_tree_hash",String.class),
                row.get("artifact_version",Long.class),row.get("created_at",OffsetDateTime.class));
    }
}
