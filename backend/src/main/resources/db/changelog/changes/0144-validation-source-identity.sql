--liquibase formatted sql
--changeset rvport:0144-validation-source-identity
-- 不回填旧运行：缺少冻结身份的记录继续作为历史事实。
CREATE TABLE validation_build_batches (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    actor_id uuid NOT NULL REFERENCES users(id),
    idempotency_key varchar(200),
    request_hash varchar(64) NOT NULL,
    source_revision_id uuid NOT NULL REFERENCES source_revisions(id),
    source_identity varchar(64) NOT NULL,
    selection_mode varchar(16) NOT NULL CHECK(selection_mode IN ('CURRENT','HISTORY')),
    snapshot jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(project_id,actor_id,idempotency_key)
);
CREATE INDEX validation_build_source_idx ON validation_build_batches(project_id,source_identity,created_at DESC);
ALTER TABLE source_deploy_runs ADD COLUMN validation_build_run_id uuid REFERENCES build_runs(id);
ALTER TABLE source_deploy_runs ADD COLUMN validation_source_identity varchar(64);
CREATE UNIQUE INDEX source_deploy_validation_build_idx ON source_deploy_runs(validation_build_run_id)
    WHERE validation_build_run_id IS NOT NULL;
CREATE TABLE validation_artifact_leases (
    build_run_id uuid PRIMARY KEY REFERENCES build_runs(id) ON DELETE CASCADE,
    task_id uuid NOT NULL REFERENCES tasks(id),
    attempt_id uuid NOT NULL,
    expires_at timestamptz NOT NULL
);
CREATE TABLE validation_test_batches (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    build_batch_id uuid NOT NULL REFERENCES validation_build_batches(id),
    actor_id uuid NOT NULL REFERENCES users(id),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE validation_test_requests (
    test_batch_id uuid NOT NULL REFERENCES validation_test_batches(id) ON DELETE CASCADE,
    role varchar(16) NOT NULL CHECK(role IN ('SOURCE','TARGET')),
    request_hash varchar(64) NOT NULL,
    task_id uuid NOT NULL REFERENCES tasks(id),
    PRIMARY KEY(test_batch_id,role)
);
