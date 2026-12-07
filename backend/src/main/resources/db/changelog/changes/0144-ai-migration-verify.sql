--liquibase formatted sql

--changeset rvport:0144-ai-migration-verify-runs
CREATE TABLE ai_migration_verify_runs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id uuid NOT NULL REFERENCES projects(id),
    task_id uuid UNIQUE REFERENCES tasks(id),
    migration_run_id uuid NOT NULL REFERENCES ai_migration_runs(id),
    status text NOT NULL,
    summary jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    started_at timestamptz,
    finished_at timestamptz,
    CONSTRAINT ai_migration_verify_runs_status_chk CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMEOUT'))
);

CREATE INDEX ai_migration_verify_runs_migration_run_idx ON ai_migration_verify_runs (migration_run_id, created_at DESC);
CREATE INDEX ai_migration_verify_runs_project_created_idx ON ai_migration_verify_runs (project_id, created_at DESC);

--changeset rvport:0144-ai-migration-verify-checks
ALTER TABLE tasks DROP CONSTRAINT tasks_type_chk;
ALTER TABLE tasks ADD CONSTRAINT tasks_type_chk CHECK(type IN (
    'SOURCE_GIT_SYNC','SOURCE_DEPLOY','ENV_TEST_CONNECTION','ENV_COLLECT','ENV_RUN_SCRIPT',
    'DEPENDENCY_ANALYSIS','DEPENDENCY_AUTO_FIX','KB_SCAN','REPORT_GENERATE','REPORT_COMPARE','RECHECK_DIFF',
    'BUILD_VALIDATION','AUTOMATED_TEST','TEST_LOG_COMPARE','ARCHIVE_PROJECT','FLOATING_POINT_ANALYSIS',
    'MEMORY_ORDER_ANALYSIS','AI_MIGRATION','AI_MIGRATION_VERIFY'
));
