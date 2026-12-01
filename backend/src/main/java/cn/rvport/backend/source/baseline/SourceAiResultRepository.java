package cn.rvport.backend.source.baseline;

import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.springframework.stereotype.Repository;

/** 已验证结果只登记一次；晚到 attempt 不能替换结果，事务由任务 fencing 包围。 */
@Repository
public class SourceAiResultRepository {
    private final DSLContext dsl;
    public SourceAiResultRepository(DSLContext dsl) {this.dsl=dsl;}
    public record Result(UUID runId,UUID taskId,UUID projectId,UUID actorId,String inputHash,UUID sessionId,
            String projectBaseCommit,String snapshotCommit,String sourceTreeHash,String runBaseCommit,String runResultCommit,
            String payloadPath,String payloadSha256,JSONB response) { }
    public Optional<Result> find(UUID project,UUID task) {
        return dsl.fetchOptional("select * from source_ai_validated_results where project_id=? and task_id=?",project,task)
                .map(row->new Result(row.get("run_id",UUID.class),row.get("task_id",UUID.class),row.get("project_id",UUID.class),
                        row.get("actor_id",UUID.class),row.get("input_hash",String.class),row.get("session_id",UUID.class),
                        row.get("project_base_commit",String.class),row.get("snapshot_commit",String.class),row.get("source_tree_hash",String.class),
                        row.get("run_base_commit",String.class),row.get("run_result_commit",String.class),row.get("payload_path",String.class),
                        row.get("payload_sha256",String.class),row.get("response",JSONB.class)));
    }

    public void requireNoRollback(UUID task) {
        if(Boolean.TRUE.equals(dsl.fetchOne("""
                select exists(select 1 from migration_rollback_operations o join ai_migration_runs r on r.id=o.run_id
                    where r.task_id=? and o.state<>'FAILED')
                """,task).get(0,Boolean.class)))throw SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED");
    }

    /** 调用方持有项目锁；覆盖轻量复检到获得源码写会话之间的并发窗口。 */
    public void requireReportIdentity(cn.rvport.backend.ai.migration.AiMigrationInput input) {
        if(input.reportId()==null)throw SourceWorkspace.conflict("SOURCE_MIGRATION_PUBLICATION_INVALID");
        var row=dsl.fetchOne("""
                select d.review_revision,d.migration_projection_version from report_review_runs r
                join report_review_drafts d on d.report_id=r.report_id
                where r.report_id=? and r.project_id=? and r.source_revision_id=? and r.context_hash=? and r.publish_state='CURRENT'
                """,input.reportId(),input.projectId(),input.sourceRevisionId(),input.reportContextHash());
        Object review=input.executionContext().get("reportReviewRevision"),projection=input.executionContext().get("reportMigrationProjectionVersion");
        if(row==null || !(review instanceof Number r) || !(projection instanceof Number p)
                || r.longValue()!=row.get("review_revision",Long.class) || p.longValue()!=row.get("migration_projection_version",Long.class))
            throw new cn.rvport.backend.common.error.ApiException(org.springframework.http.HttpStatus.CONFLICT,"AI_MIGRATION_REPORT_STALE",
                    "报告输入已经变化，请重新发起迁移 / Report input changed; start a new migration");
    }
    public void insert(Result result) {
        int count=dsl.execute("""
                insert into source_ai_validated_results(run_id,task_id,project_id,actor_id,input_hash,session_id,
                    project_base_commit,snapshot_commit,source_tree_hash,run_base_commit,run_result_commit,payload_path,payload_sha256)
                select ?,?,?,?,?,?,?,?,?,?,?,?,? from ai_migration_runs r join source_repair_sessions s
                    on s.project_id=r.project_id and s.task_id=r.task_id
                where r.id=? and r.task_id=? and r.project_id=? and s.id=? and s.actor_id=?
                    and s.kind='AI_REPAIR' and s.status='ACTIVE' and s.expected_head=?
                on conflict do nothing
                """,result.runId(),result.taskId(),result.projectId(),result.actorId(),result.inputHash(),result.sessionId(),
                result.projectBaseCommit(),result.snapshotCommit(),result.sourceTreeHash(),result.runBaseCommit(),result.runResultCommit(),
                result.payloadPath(),result.payloadSha256(),result.runId(),result.taskId(),result.projectId(),result.sessionId(),
                result.actorId(),result.projectBaseCommit());
        if(count!=1)throw SourceWorkspace.conflict("SOURCE_MIGRATION_PUBLICATION_INVALID");
    }
    public void rebind(Result expected,UUID session) {
        if(dsl.execute("update source_ai_validated_results set session_id=? where task_id=? and session_id=? and response is null",
                session,expected.taskId(),expected.sessionId())!=1)throw SourceWorkspace.conflict("SOURCE_WORKSPACE_CHANGED");
    }
    public void complete(Result expected,JSONB response) {
        if(dsl.execute("update source_ai_validated_results set response=?::jsonb where task_id=? and session_id=? and response is null",
                response,expected.taskId(),expected.sessionId())!=1)throw SourceWorkspace.conflict("SOURCE_WORKSPACE_CHANGED");
    }
}
