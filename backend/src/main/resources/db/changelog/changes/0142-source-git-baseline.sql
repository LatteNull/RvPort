--liquibase formatted sql

--changeset rvport:0142-source-git-baseline
-- 项目仓库身份与运行仓库身份分离；旧项目不自动初始化或移动活动源码。
CREATE TABLE source_workspaces (
    project_id uuid PRIMARY KEY REFERENCES projects(id),
    origin_type text NOT NULL CHECK(origin_type IN ('GIT','ARCHIVE')),
    initial_commit text NOT NULL CHECK(initial_commit ~ '^([0-9a-f]{40}|[0-9a-f]{64})$'),
    baseline_commit text NOT NULL,
    head_commit text NOT NULL,
    baseline_revision_id uuid NOT NULL,
    head_revision_id uuid NOT NULL,
    state text NOT NULL CHECK(state IN ('READY','EDITING','BASELINE_PENDING','RECOVERY_REQUIRED')),
    version bigint NOT NULL DEFAULT 1 CHECK(version>0),
    baseline_generation bigint NOT NULL DEFAULT 1 CHECK(baseline_generation>0),
    lease_generation bigint NOT NULL DEFAULT 0 CHECK(lease_generation>=0),
    repository_path text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY(project_id,baseline_revision_id) REFERENCES source_revisions(project_id,id),
    FOREIGN KEY(project_id,head_revision_id) REFERENCES source_revisions(project_id,id),
    CHECK(state<>'READY' OR baseline_commit=head_commit),
    CHECK(state<>'BASELINE_PENDING' OR baseline_commit<>head_commit)
);

CREATE TABLE source_commit_records (
    project_id uuid NOT NULL REFERENCES source_workspaces(project_id),
    commit_sha text NOT NULL CHECK(commit_sha ~ '^([0-9a-f]{40}|[0-9a-f]{64})$'),
    parent_commit text,
    tree_sha text NOT NULL CHECK(tree_sha ~ '^([0-9a-f]{40}|[0-9a-f]{64})$'),
    revision_id uuid NOT NULL UNIQUE,
    sequence bigint NOT NULL CHECK(sequence>0),
    origin text NOT NULL CHECK(origin IN ('IMPORT','AI_REPAIR','AI_REVERT','MANUAL_REPAIR')),
    actor_id uuid NOT NULL REFERENCES users(id),
    task_id uuid REFERENCES tasks(id),
    summary text NOT NULL,
    summary_en text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(project_id,commit_sha),
    UNIQUE(project_id,commit_sha,revision_id),
    UNIQUE(project_id,sequence),
    FOREIGN KEY(project_id,revision_id) REFERENCES source_revisions(project_id,id)
);
-- 首次初始化同一事务先插 workspace 再插记录，因此引用在提交时检查。
ALTER TABLE source_workspaces ADD CONSTRAINT source_workspace_initial_fk
    FOREIGN KEY(project_id,initial_commit) REFERENCES source_commit_records(project_id,commit_sha) DEFERRABLE INITIALLY DEFERRED;
ALTER TABLE source_workspaces ADD CONSTRAINT source_workspace_baseline_fk
    FOREIGN KEY(project_id,baseline_commit,baseline_revision_id) REFERENCES source_commit_records(project_id,commit_sha,revision_id) DEFERRABLE INITIALLY DEFERRED;
ALTER TABLE source_workspaces ADD CONSTRAINT source_workspace_head_fk
    FOREIGN KEY(project_id,head_commit,head_revision_id) REFERENCES source_commit_records(project_id,commit_sha,revision_id) DEFERRABLE INITIALLY DEFERRED;

CREATE TABLE source_repair_sessions (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL REFERENCES source_workspaces(project_id),
    actor_id uuid NOT NULL REFERENCES users(id),
    task_id uuid REFERENCES tasks(id),
    attempt_id uuid,
    kind text NOT NULL CHECK(kind IN ('MANUAL_REPAIR','AI_REPAIR','AI_REVERT','IMPORT')),
    expected_head text NOT NULL,
    expected_version bigint NOT NULL CHECK(expected_version>0),
    lease_generation bigint NOT NULL CHECK(lease_generation>0),
    status text NOT NULL CHECK(status IN ('ACTIVE','PUBLISHING','PUBLISHED','ABORTED','EXPIRED','RECOVERY_REQUIRED')),
    expires_at timestamptz NOT NULL,
    candidate_path text NOT NULL,
    input_identity jsonb NOT NULL DEFAULT '{}',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(project_id,id),
    FOREIGN KEY(project_id,expected_head) REFERENCES source_commit_records(project_id,commit_sha),
    CHECK((task_id IS NULL)=(attempt_id IS NULL)),
    CHECK(kind NOT IN ('AI_REPAIR') OR task_id IS NOT NULL)
);
CREATE UNIQUE INDEX source_one_writer ON source_repair_sessions(project_id)
    WHERE status IN ('ACTIVE','PUBLISHING','RECOVERY_REQUIRED');

CREATE TABLE source_publication_operations (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL,
    session_id uuid NOT NULL,
    operation_key text NOT NULL CHECK(length(operation_key) BETWEEN 1 AND 200),
    request_hash text NOT NULL,
    state text NOT NULL CHECK(state IN ('PREPARING','REGISTERED','COMPLETED','ABORTED','RECOVERY_REQUIRED')),
    prepared jsonb NOT NULL DEFAULT '{}',
    response jsonb,
    reason_code text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(project_id,session_id,operation_key),
    UNIQUE(project_id,id),
    FOREIGN KEY(project_id,session_id) REFERENCES source_repair_sessions(project_id,id)
);
CREATE INDEX source_publication_recovery ON source_publication_operations(updated_at)
    WHERE state IN ('PREPARING','REGISTERED','RECOVERY_REQUIRED');

CREATE TABLE source_baseline_confirmations (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL REFERENCES source_workspaces(project_id),
    actor_id uuid NOT NULL REFERENCES users(id),
    idempotency_key text NOT NULL CHECK(length(idempotency_key) BETWEEN 1 AND 200),
    request_hash text NOT NULL,
    old_commit text NOT NULL,
    new_commit text NOT NULL,
    old_revision_id uuid NOT NULL,
    new_revision_id uuid NOT NULL,
    generation bigint NOT NULL CHECK(generation>1),
    mode text NOT NULL CHECK(mode IN ('NONE','KB_STANDARD','KB_AI_ENHANCED')),
    input_snapshot jsonb NOT NULL,
    response jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(project_id,actor_id,idempotency_key),
    UNIQUE(project_id,generation),
    UNIQUE(project_id,id),
    FOREIGN KEY(project_id,old_commit) REFERENCES source_commit_records(project_id,commit_sha),
    FOREIGN KEY(project_id,new_commit) REFERENCES source_commit_records(project_id,commit_sha),
    FOREIGN KEY(project_id,old_revision_id) REFERENCES source_revisions(project_id,id),
    FOREIGN KEY(project_id,new_revision_id) REFERENCES source_revisions(project_id,id)
);

CREATE TABLE source_baseline_analysis_chains (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL,
    confirmation_id uuid NOT NULL UNIQUE,
    actor_id uuid NOT NULL REFERENCES users(id),
    version bigint NOT NULL DEFAULT 1 CHECK(version>0),
    status text NOT NULL CHECK(status IN ('PENDING_KB','KB_RUNNING','PENDING_REPORT','REPORT_RUNNING','SUCCEEDED','FAILED','BLOCKED','SUPERSEDED')),
    input_snapshot jsonb NOT NULL,
    report_guard jsonb NOT NULL,
    reason_code text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(project_id,id),
    FOREIGN KEY(project_id,confirmation_id) REFERENCES source_baseline_confirmations(project_id,id)
);
CREATE TABLE source_baseline_chain_steps (
    chain_id uuid NOT NULL REFERENCES source_baseline_analysis_chains(id),
    step text NOT NULL CHECK(step IN ('KB','REPORT')),
    task_id uuid UNIQUE REFERENCES tasks(id),
    run_id uuid,
    version bigint NOT NULL DEFAULT 1 CHECK(version>0),
    status text NOT NULL CHECK(status IN ('PENDING','QUEUED','RUNNING','SUCCEEDED','FAILED','CANCELLED')),
    PRIMARY KEY(chain_id,step)
);

-- 迁移可由报告专项条目驱动，scan_run_id 仅保留原运行的可空溯源。
ALTER TABLE ai_migration_runs ALTER COLUMN scan_run_id DROP NOT NULL;
ALTER TABLE ai_migration_runs ADD COLUMN source_revision_id uuid REFERENCES source_revisions(id);
CREATE TABLE source_migration_publications (
    run_id uuid NOT NULL REFERENCES ai_migration_runs(id),
    result_version bigint NOT NULL CHECK(result_version>0),
    project_id uuid NOT NULL,
    operation_id uuid NOT NULL UNIQUE,
    project_base_commit text NOT NULL,
    project_result_commit text NOT NULL,
    run_base_commit text NOT NULL,
    run_result_commit text NOT NULL,
    source_tree_hash text NOT NULL,
    artifact_version bigint NOT NULL CHECK(artifact_version>0),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(run_id,result_version),
    FOREIGN KEY(project_id,operation_id) REFERENCES source_publication_operations(project_id,id),
    FOREIGN KEY(project_id,project_base_commit) REFERENCES source_commit_records(project_id,commit_sha),
    FOREIGN KEY(project_id,project_result_commit) REFERENCES source_commit_records(project_id,commit_sha)
);
ALTER TABLE report_review_drafts ADD COLUMN migration_projection_version bigint NOT NULL DEFAULT 0 CHECK(migration_projection_version>=0);
CREATE TABLE report_migration_projection_jobs (
    run_id uuid NOT NULL REFERENCES ai_migration_runs(id),
    result_version bigint NOT NULL CHECK(result_version>0),
    report_id uuid NOT NULL REFERENCES report_review_runs(report_id),
    state text NOT NULL CHECK(state IN ('PENDING','APPLIED','SUPERSEDED','FAILED')),
    payload jsonb NOT NULL,
    reason_code text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(run_id,result_version,report_id)
);
CREATE INDEX report_migration_projection_pending ON report_migration_projection_jobs(updated_at) WHERE state='PENDING';

--changeset rvport:0142-source-operation-receipts
CREATE TABLE source_operation_receipts (
    project_id uuid NOT NULL REFERENCES projects(id),
    actor_id uuid NOT NULL REFERENCES users(id),
    operation text NOT NULL,
    idempotency_key text NOT NULL CHECK(length(idempotency_key) BETWEEN 1 AND 200),
    request_hash text NOT NULL,
    response jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(project_id,actor_id,operation,idempotency_key)
);

--changeset rvport:0142-source-events
ALTER TABLE task_events ADD COLUMN source jsonb;
ALTER TABLE task_events ADD COLUMN message_en text;
ALTER TABLE task_events ADD CONSTRAINT task_events_source_object CHECK(source IS NULL OR jsonb_typeof(source)='object');

--changeset rvport:0142-report-ai-budget
-- 预算归属任务而非计划或 attempt；部署切换协议与重试均不能重置已消耗预算。
CREATE TABLE report_ai_execution_budgets (
    task_id uuid PRIMARY KEY REFERENCES tasks(id),
    charged_seconds bigint NOT NULL DEFAULT 0 CHECK(charged_seconds>=0)
);
CREATE TABLE report_ai_execution_reservations (
    id uuid PRIMARY KEY,
    task_id uuid NOT NULL REFERENCES report_ai_execution_budgets(task_id),
    attempt_id uuid NOT NULL,
    reserved_seconds bigint NOT NULL CHECK(reserved_seconds BETWEEN 1 AND 7200),
    settled boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now()
);

--changeset rvport:0142-source-ai-validated-results
-- 仅 Worker 完整校验后写入；执行器无法挂载私有结果目录。重试只恢复发布，不重新调用模型。
CREATE TABLE source_ai_validated_results (
    run_id uuid PRIMARY KEY REFERENCES ai_migration_runs(id),
    task_id uuid NOT NULL UNIQUE REFERENCES tasks(id),
    project_id uuid NOT NULL REFERENCES source_workspaces(project_id),
    actor_id uuid NOT NULL REFERENCES users(id),
    input_hash text NOT NULL,
    session_id uuid NOT NULL,
    project_base_commit text NOT NULL,
    snapshot_commit text NOT NULL,
    source_tree_hash text NOT NULL,
    run_base_commit text NOT NULL,
    run_result_commit text NOT NULL,
    payload_path text NOT NULL,
    payload_sha256 text NOT NULL,
    response jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY(project_id,session_id) REFERENCES source_repair_sessions(project_id,id),
    FOREIGN KEY(project_id,project_base_commit) REFERENCES source_commit_records(project_id,commit_sha)
);

--changeset rvport:0142-migration-rollback-operations
-- 回滚视图与项目发布分开版本化；重启只恢复已登记操作，旧运行终态不变。
CREATE TABLE migration_rollback_operations (
    id uuid PRIMARY KEY,
    run_id uuid NOT NULL REFERENCES ai_migration_runs(id),
    project_id uuid NOT NULL REFERENCES source_workspaces(project_id),
    actor_id uuid NOT NULL REFERENCES users(id),
    session_id uuid NOT NULL REFERENCES source_repair_sessions(id),
    idempotency_key text NOT NULL CHECK(length(idempotency_key) BETWEEN 1 AND 200),
    request_hash text NOT NULL,
    target text NOT NULL CHECK(target IN ('hard','commit','working-tree')),
    target_commit text NOT NULL,
    prior_run_head text NOT NULL,
    marker_commit text,
    run_view_version bigint NOT NULL CHECK(run_view_version>1),
    effective_publication_version bigint NOT NULL CHECK(effective_publication_version>=0),
    state text NOT NULL CHECK(state IN ('PREPARING','PREPARED','PUBLISHED','COMPLETED','FAILED')),
    publication jsonb,
    response jsonb,
    reason_code text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(run_id,actor_id,idempotency_key),
    UNIQUE(run_id,run_view_version)
);
CREATE UNIQUE INDEX migration_rollback_one_active ON migration_rollback_operations(run_id) WHERE state IN ('PREPARING','PREPARED','PUBLISHED');
