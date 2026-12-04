package cn.rvport.backend.ai.migration;

import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

/** 只读取冻结身份和状态；不加载报告正文、运行结果或补丁。 */
@Repository
public class AiMigrationWorkflowRepository {
    private final DSLContext dsl;
    public AiMigrationWorkflowRepository(DSLContext dsl) { this.dsl=dsl; }

    private static final String SOURCE_MATCH="""
            r.source_revision_id=w.baseline_revision_id
            and t.input_snapshot->'sourceBaseline'->>'projectId'=w.project_id::text
            and t.input_snapshot->'sourceBaseline'->>'sourceRevisionId'=w.baseline_revision_id::text
            and t.input_snapshot->'sourceBaseline'->>'baselineCommit'=w.baseline_commit
            and t.input_snapshot->'sourceBaseline'->>'headCommit'=w.head_commit
            and t.input_snapshot->'sourceBaseline'->>'baselineGeneration'=w.baseline_generation::text
            and t.input_snapshot->>'sourceRevisionId'=r.source_revision_id::text
            and t.input_snapshot->>'migrationRunId'=r.id::text
            """;

    public Optional<String> current(UUID project,AiMigrationReportSource.CurrentReport report) {
        return dsl.fetchOptional("""
                select t.status from ai_migration_runs r
                join tasks t on t.id=r.task_id and t.project_id=r.project_id
                join source_workspaces w on w.project_id=r.project_id and w.state='READY'
                where r.project_id=? and
                """+SOURCE_MATCH+"""
                and r.report_id=? and r.report_context_hash=?
                and t.input_snapshot->>'reportId'=r.report_id::text
                and t.input_snapshot->>'reportContextHash'=r.report_context_hash
                and t.input_snapshot->'executionContext'->>'reportReviewRevision'=?
                and t.input_snapshot->'executionContext'->>'reportMigrationProjectionVersion'=?
                and not exists(select 1 from source_migration_publications p where p.run_id=r.id
                    and (p.project_id<>w.project_id or p.project_base_commit<>w.baseline_commit
                         or p.project_result_commit<>w.head_commit))
                order by r.created_at desc,r.id desc limit 1
                """,project,report.reportId(),report.contextHash(),Long.toString(report.reviewRevision()),
                Long.toString(report.migrationProjectionVersion())).map(row->row.get("status",String.class));
    }

    /** 自身编辑只在实际 attempt、会话和冻结身份都匹配时可见为 RUNNING。 */
    public boolean ownEditing(UUID project,AiMigrationReportSource.CurrentReport report) {
        return dsl.fetchOptional("""
                select 1 from ai_migration_runs r
                join tasks t on t.id=r.task_id and t.project_id=r.project_id and t.status='RUNNING'
                join source_workspaces w on w.project_id=r.project_id and w.state='EDITING'
                join source_repair_sessions s on s.project_id=r.project_id and s.task_id=t.id
                    and s.actor_id=t.created_by and s.kind='AI_REPAIR' and s.status='ACTIVE' and s.expires_at>now()
                    and s.expected_head=w.head_commit and s.expected_version=w.version and s.lease_generation=w.lease_generation
                    and s.input_identity->>'migrationRunId'=r.id::text
                join task_runtime_handles h on h.id=s.attempt_id and h.task_id=t.id and h.project_id=r.project_id
                    and h.handle_type='TASK' and h.status='ACTIVE'
                join report_review_runs rr on rr.report_id=r.report_id and rr.project_id=r.project_id
                    and rr.source_revision_id=r.source_revision_id and rr.context_hash=r.report_context_hash
                    and rr.publish_state='CURRENT'
                join report_review_drafts d on d.report_id=rr.report_id
                where r.project_id=? and r.report_id=? and r.report_context_hash=? and
                """+SOURCE_MATCH+"""
                and t.input_snapshot->>'reportId'=r.report_id::text
                and t.input_snapshot->>'reportContextHash'=r.report_context_hash
                and t.input_snapshot->'executionContext'->>'reportReviewRevision'=d.review_revision::text
                and t.input_snapshot->'executionContext'->>'reportMigrationProjectionVersion'=d.migration_projection_version::text
                """,project,report.reportId(),report.contextHash()).isPresent();
    }

    public Optional<Boolean> latestIdentityKnown(UUID project) {
        return dsl.fetchOptional("""
                select (r.source_revision_id is not null and r.report_id is not null and r.report_context_hash is not null
                    and t.input_snapshot#>>'{sourceBaseline,baselineCommit}' is not null
                    and t.input_snapshot#>>'{sourceBaseline,headCommit}' is not null
                    and t.input_snapshot#>>'{sourceBaseline,projectId}' is not null
                    and t.input_snapshot#>>'{sourceBaseline,sourceRevisionId}' is not null
                    and t.input_snapshot#>>'{sourceBaseline,baselineGeneration}' is not null
                    and t.input_snapshot->>'sourceRevisionId' is not null
                    and t.input_snapshot->>'migrationRunId' is not null
                    and t.input_snapshot->>'reportId' is not null
                    and t.input_snapshot->>'reportContextHash' is not null
                    and t.input_snapshot#>>'{executionContext,reportReviewRevision}' is not null
                    and t.input_snapshot#>>'{executionContext,reportMigrationProjectionVersion}' is not null) as known
                from ai_migration_runs r left join tasks t on t.id=r.task_id and t.project_id=r.project_id
                where r.project_id=? order by r.created_at desc,r.id desc limit 1
                """,project).map(row->row.get("known",Boolean.class));
    }
}
