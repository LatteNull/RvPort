package cn.rvport.backend.source.baseline;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.springframework.stereotype.Repository;

/** 与源码/报告共用项目锁；调用方必须在同一事务持锁后执行写入。 */
@Repository
public class SourceWorkspaceRepository {
    private final DSLContext dsl;

    public SourceWorkspaceRepository(DSLContext dsl) { this.dsl = dsl; }

    public void lockProject(UUID project) {
        dsl.fetch("select pg_advisory_xact_lock(hashtextextended('rvport-kb-context:' || cast(? as text),0))", project);
        dsl.fetch("select id from projects where id=? for update", project);
    }

    public Optional<SourceWorkspace> find(UUID project) {
        return dsl.fetchOptional("select * from source_workspaces where project_id=?", project).map(this::workspace);
    }

    public void initialize(SourceWorkspace workspace, String tree, UUID actor, String summary, String summaryEn) {
        if (workspace.state() != SourceWorkspace.State.READY || !workspace.initialCommit().equals(workspace.headCommit())
                || !workspace.baselineRevisionId().equals(workspace.headRevisionId())) {
            throw new IllegalArgumentException("SOURCE_INITIAL_BASELINE_INVALID");
        }
        SourceWorkspace.requireCommit(tree);
        dsl.execute("""
                insert into source_workspaces(project_id,origin_type,initial_commit,baseline_commit,head_commit,
                    baseline_revision_id,head_revision_id,state,version,baseline_generation,lease_generation,repository_path)
                values(?,?,?,?,?,?,?,'READY',?,?,?,?)
                """,workspace.projectId(),workspace.originType(),workspace.initialCommit(),workspace.baselineCommit(),workspace.headCommit(),
                workspace.baselineRevisionId(),workspace.headRevisionId(),workspace.version(),workspace.baselineGeneration(),
                workspace.leaseGeneration(),workspace.repositoryPath());
        recordCommit(workspace.projectId(), workspace.headCommit(), null, tree, workspace.headRevisionId(),
                "IMPORT", actor, null, summary, summaryEn);
    }

    public void recordCommit(UUID project, String commit, String parent, String tree, UUID revision,
            String origin, UUID actor, UUID task, String summary, String summaryEn) {
        SourceWorkspace.requireCommit(commit); SourceWorkspace.requireCommit(tree);
        if (parent != null) SourceWorkspace.requireCommit(parent);
        dsl.execute("""
                insert into source_commit_records(project_id,commit_sha,parent_commit,tree_sha,revision_id,sequence,
                    origin,actor_id,task_id,summary,summary_en)
                select ?,?,?,?,?,coalesce(max(sequence),0)+1,?,?,?,?,? from source_commit_records where project_id=?
                """, project,commit,parent,tree,revision,origin,actor,task,summary,summaryEn,project);
    }

    public record Commit(String commit, String parentCommit, String tree, UUID revisionId, long sequence,
            String origin, UUID actorId, UUID taskId, String summary, String summaryEn, java.time.OffsetDateTime createdAt) {
        public Commit(String commit,String parentCommit,String tree,UUID revisionId,long sequence,String origin,
                UUID actorId,UUID taskId,String summary,String summaryEn) {
            this(commit,parentCommit,tree,revisionId,sequence,origin,actorId,taskId,summary,summaryEn,null);
        }
    }

    public Optional<Commit> commit(UUID project, String hash) {
        return dsl.fetchOptional("select * from source_commit_records where project_id=? and commit_sha=?", project, hash)
                .map(this::commit);
    }

    public Optional<Commit> revision(UUID project, UUID revision) {
        return dsl.fetchOptional("select * from source_commit_records where project_id=? and revision_id=?", project, revision)
                .map(this::commit);
    }

    /** 旧固定 revision 保持历史验证能力；受管理候选必须曾被确认，不能借显式 revision 绕过。 */
    public boolean confirmedForValidation(UUID project,UUID revision) {
        return Boolean.TRUE.equals(dsl.fetchOne("""
                select exists(select 1 from source_revisions r where r.project_id=? and r.id=? and (
                    not exists(select 1 from source_commit_records c where c.project_id=r.project_id and c.revision_id=r.id)
                    or exists(select 1 from source_workspaces w join source_commit_records c
                        on c.project_id=w.project_id and c.commit_sha=w.initial_commit
                        where w.project_id=r.project_id and c.revision_id=r.id)
                    or exists(select 1 from source_baseline_confirmations b where b.project_id=r.project_id and b.new_revision_id=r.id)))
                """,project,revision).get(0,Boolean.class));
    }

    public boolean acquireLease(SourceWorkspace expected) {
        return dsl.execute("""
                update source_workspaces set state='EDITING',version=version+1,lease_generation=lease_generation+1,updated_at=now()
                where project_id=? and version=? and head_commit=? and state in ('READY','BASELINE_PENDING')
                """,expected.projectId(),expected.version(),expected.headCommit())==1;
    }

    public boolean releaseLease(SourceWorkspace expected) {
        return dsl.execute("""
                update source_workspaces set state=case when head_commit=baseline_commit then 'READY' else 'BASELINE_PENDING' end,
                    version=version+1,updated_at=now()
                where project_id=? and version=? and lease_generation=? and state='EDITING'
                """,expected.projectId(),expected.version(),expected.leaseGeneration())==1;
    }

    public List<Commit> commits(UUID project, long snapshotSequence, long beforeSequence, int limit) {
        if (snapshotSequence < 1 || beforeSequence < 1 || limit < 1 || limit > 100) throw new IllegalArgumentException("SOURCE_PAGE_INVALID");
        return dsl.fetch("""
                select * from source_commit_records where project_id=? and sequence<=? and sequence<?
                order by sequence desc limit ?
                """,project,snapshotSequence,beforeSequence,limit).map(this::commit);
    }

    /** 只返回当前确认代对应的链摘要，避免刷新后丢失入口；不读取配置快照或个人凭据。 */
    public Optional<Map<String,Object>> currentChain(UUID project) {
        return dsl.fetchOptional("""
                select c.id "chainId",c.confirmation_id "confirmationId",c.actor_id "actorId",
                    c.version "version",c.status "status",c.reason_code "reasonCode"
                from source_baseline_analysis_chains c
                join source_baseline_confirmations b on b.id=c.confirmation_id and b.project_id=c.project_id
                join source_workspaces w on w.project_id=c.project_id and w.baseline_generation=b.generation
                where c.project_id=?
                """,project).map(Record::intoMap);
    }

    public long pendingCount(SourceWorkspace workspace) {
        return dsl.fetchOne("""
                select count(*) as total from source_commit_records c
                where c.project_id=? and c.sequence>(select sequence from source_commit_records where project_id=? and commit_sha=?)
                """,workspace.projectId(),workspace.projectId(),workspace.baselineCommit()).get("total",Long.class);
    }

    public boolean changeState(SourceWorkspace expected, SourceWorkspace.State next) {
        return dsl.execute("""
                update source_workspaces set state=?,version=version+1,updated_at=now()
                where project_id=? and version=? and head_commit=? and state=?
                """,next.name(),expected.projectId(),expected.version(),expected.headCommit(),expected.state().name())==1;
    }

    public boolean advanceHead(SourceWorkspace expected, String newHead, UUID revision, long leaseGeneration) {
        SourceWorkspace.requireCommit(newHead);
        return dsl.execute("""
                update source_workspaces set head_commit=?,head_revision_id=?,
                    state=case when baseline_commit=? then 'READY' else 'BASELINE_PENDING' end,
                    version=version+1,updated_at=now()
                where project_id=? and head_commit=? and version=? and lease_generation=? and state='EDITING'
                """,newHead,revision,newHead,expected.projectId(),expected.headCommit(),expected.version(),leaseGeneration)==1;
    }

    public boolean confirm(SourceWorkspace expected) {
        return dsl.execute("""
                update source_workspaces set baseline_commit=head_commit,baseline_revision_id=head_revision_id,
                    state='READY',version=version+1,baseline_generation=baseline_generation+1,updated_at=now()
                where project_id=? and head_commit=? and baseline_commit=? and version=? and state='BASELINE_PENDING'
                """,expected.projectId(),expected.headCommit(),expected.baselineCommit(),expected.version())==1;
    }

    private Commit commit(Record row) {
        return new Commit(row.get("commit_sha",String.class),row.get("parent_commit",String.class),row.get("tree_sha",String.class),
                row.get("revision_id",UUID.class),row.get("sequence",Long.class),row.get("origin",String.class),row.get("actor_id",UUID.class),
                row.get("task_id",UUID.class),row.get("summary",String.class),row.get("summary_en",String.class),row.get("created_at",java.time.OffsetDateTime.class));
    }

    private SourceWorkspace workspace(Record row) {
        return new SourceWorkspace(row.get("project_id",UUID.class),row.get("origin_type",String.class),row.get("initial_commit",String.class),
                row.get("baseline_commit",String.class),row.get("head_commit",String.class),row.get("baseline_revision_id",UUID.class),
                row.get("head_revision_id",UUID.class),SourceWorkspace.State.valueOf(row.get("state",String.class)),row.get("version",Long.class),
                row.get("baseline_generation",Long.class),row.get("lease_generation",Long.class),row.get("repository_path",String.class));
    }
}
