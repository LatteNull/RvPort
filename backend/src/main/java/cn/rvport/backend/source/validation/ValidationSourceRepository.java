package cn.rvport.backend.source.validation;

import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

/** 不按任务是否成功推断发布；读取项目 Git 的正式发布关系。 */
@Repository
public class ValidationSourceRepository {
    private final DSLContext dsl;
    public ValidationSourceRepository(DSLContext dsl) { this.dsl = dsl; }

    /** 验证修复有独立运行身份，不能套用 AI_REPAIR 的迁移发布映射。 */
    public boolean verifyRepairMatches(UUID project, UUID operation) {
        return Boolean.TRUE.equals(dsl.fetchValue("""
                select exists(select 1 from source_publication_operations p
                join source_repair_sessions s on s.id=p.session_id and s.project_id=p.project_id
                join ai_migration_verify_runs v on v.id::text=s.input_identity->>'verifyRunId'
                    and v.project_id=s.project_id and v.task_id=s.task_id
                join ai_migration_runs r on r.id=v.migration_run_id and r.project_id=v.project_id
                where p.project_id=? and p.id=? and s.kind='VERIFY_REPAIR' and v.status='SUCCEEDED')
                """, project, operation));
    }

    public record Publication(UUID operationId, String state, String sessionKind, String sessionStatus,
            String commit, String tree, UUID revision, UUID runId, Long resultVersion, String mappedCommit,
            String mappedTree, boolean runMatches) { }

    public Optional<Publication> publication(UUID project, UUID revision) {
        return dsl.fetchOptional("""
                select p.id,p.state,s.kind,s.status,p.response->>'commit' commit,
                    p.prepared->>'tree' tree,p.response->>'sourceRevisionId' revision,
                    m.run_id,m.result_version,m.project_result_commit,m.source_tree_hash,
                    (r.project_id=s.project_id and ((s.kind='AI_REPAIR' and r.task_id=s.task_id)
                      or (s.kind='AI_REVERT' and s.input_identity->>'migrationRunId'=r.id::text))) run_matches
                from source_publication_operations p
                join source_repair_sessions s on s.project_id=p.project_id and s.id=p.session_id
                left join source_migration_publications m on m.project_id=p.project_id and m.operation_id=p.id
                left join ai_migration_runs r on r.id=m.run_id
                where p.project_id=? and p.response->>'sourceRevisionId'=? and p.response->>'status'='PUBLISHED'
                """, project, revision.toString()).map(r -> new Publication(r.get("id", UUID.class),
                r.get("state", String.class), r.get("kind", String.class), r.get("status", String.class),
                r.get("commit", String.class), r.get("tree", String.class), r.get("revision", UUID.class),
                r.get("run_id", UUID.class), r.get("result_version", Long.class),
                r.get("project_result_commit", String.class), r.get("source_tree_hash", String.class),
                Boolean.TRUE.equals(r.get("run_matches", Boolean.class))));
    }
}
