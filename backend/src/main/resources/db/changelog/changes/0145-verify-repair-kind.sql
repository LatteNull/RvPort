--liquibase formatted sql

--changeset rvport:0145-verify-repair-kind
-- VERIFY_REPAIR：构建验证修复发布——task 溯源 verify 任务，发布由用户 API 触发（无 attempt 包围）。
ALTER TABLE source_repair_sessions DROP CONSTRAINT source_repair_sessions_kind_check;
ALTER TABLE source_repair_sessions ADD CONSTRAINT source_repair_sessions_kind_check
    CHECK(kind IN ('MANUAL_REPAIR','AI_REPAIR','AI_REVERT','IMPORT','VERIFY_REPAIR'));
-- 表级匿名 CHECK 由 PostgreSQL 按定义顺序自动命名：check=(task_id IS NULL)=(attempt_id IS NULL)、
-- check1=AI_REPAIR task 非空约束（同库重建验证见 LiquibaseMigrationTests）。
-- 真值表（fix round 1）：VERIFY_REPAIR=task 非空+attempt 空；其余 kind 同空性保持一致。
ALTER TABLE source_repair_sessions DROP CONSTRAINT source_repair_sessions_check;
ALTER TABLE source_repair_sessions ADD CONSTRAINT source_repair_sessions_task_attempt_check
    CHECK((kind='VERIFY_REPAIR' AND task_id IS NOT NULL) OR (kind<>'VERIFY_REPAIR' AND (task_id IS NULL)=(attempt_id IS NULL)));
ALTER TABLE source_repair_sessions DROP CONSTRAINT source_repair_sessions_check1;
ALTER TABLE source_repair_sessions ADD CONSTRAINT source_repair_sessions_task_required_check
    CHECK(kind NOT IN ('AI_REPAIR','VERIFY_REPAIR') OR task_id IS NOT NULL);
ALTER TABLE source_commit_records DROP CONSTRAINT source_commit_records_origin_check;
ALTER TABLE source_commit_records ADD CONSTRAINT source_commit_records_origin_check
    CHECK(origin IN ('IMPORT','AI_REPAIR','AI_REVERT','MANUAL_REPAIR','VERIFY_REPAIR'));
