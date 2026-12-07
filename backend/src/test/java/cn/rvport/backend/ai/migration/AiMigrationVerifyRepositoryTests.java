package cn.rvport.backend.ai.migration;

import static org.assertj.core.api.Assertions.assertThat;

import cn.rvport.backend.jooq.tables.AiMigrationVerifyRuns;
import cn.rvport.backend.testfixture.JooqMockDatabase;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.jooq.Field;
import org.jooq.impl.DSL;
import org.jooq.tools.jdbc.MockResult;
import org.junit.jupiter.api.Test;

/** hasActiveByMigrationRun 只认关联任务仍活跃的 verify run（PENDING 幽灵不锁死后续发起）。 */
class AiMigrationVerifyRepositoryTests {

    final ObjectMapper mapper = new ObjectMapper();
    final UUID projectId = UUID.randomUUID();
    final UUID migrationRunId = UUID.randomUUID();

    @Test
    void pendingRunWhoseTaskIsTerminalIsNotActive() throws Exception {
        try (var db = new JooqMockDatabase()) {
            var repository = new AiMigrationVerifyRepository(db.dsl(), mapper);
            db.enqueueResult(db.result(new Field<?>[]{DSL.count()}, new Object[]{0}));
            db.enqueueResult(db.result(new Field<?>[]{DSL.count()}, new Object[]{1}));

            // join tasks 后任务已 FAILED 的行被排除：count=0 → 非活跃
            assertThat(repository.hasActiveByMigrationRun(migrationRunId)).isFalse();
            // 任务仍 RUNNING 的行被计入：count=1 → 活跃
            assertThat(repository.hasActiveByMigrationRun(migrationRunId)).isTrue();

            var execution = db.lastExecution();
            var sql = execution.normalizedSql();
            assertThat(sql).contains("ai_migration_verify_runs", "join", "tasks")
                    .contains("in (?, ?, ?)").contains("in (?, ?)");
            // verify 状态只认 PENDING/RUNNING；任务活跃只认 PENDING/QUEUED/RUNNING
            var bindings = execution.bindings();
            assertThat(bindings).contains("PENDING", "RUNNING", "QUEUED", migrationRunId);
            db.verifyComplete();
        }
    }

    @Test
    void noRowsMeansNotActive() throws Exception {
        try (var db = new JooqMockDatabase()) {
            var repository = new AiMigrationVerifyRepository(db.dsl(), mapper);
            db.enqueueResult(db.result(new Field<?>[]{DSL.count()}, new Object[]{0}));
            assertThat(repository.hasActiveByMigrationRun(migrationRunId)).isFalse();
            db.verifyComplete();
        }
    }

    @Test
    void createRunWritesPENDINGStatusAndCallerSuppliedId() throws Exception {
        try (var db = new JooqMockDatabase()) {
            var repository = new AiMigrationVerifyRepository(db.dsl(), mapper);
            var verifyRunId = UUID.randomUUID();
            var taskId = UUID.randomUUID();
            var record = new cn.rvport.backend.jooq.tables.records.AiMigrationVerifyRunsRecord();
            record.setId(verifyRunId);
            db.enqueueRecord(record);

            UUID created = repository.createRun(verifyRunId, projectId, migrationRunId, taskId);

            assertThat(created).isEqualTo(verifyRunId);
            var execution = db.lastExecution();
            assertThat(execution.normalizedSql()).contains("insert into", "ai_migration_verify_runs");
            assertThat(execution.bindings()).contains(verifyRunId, projectId, migrationRunId, taskId, "PENDING");
            db.verifyComplete();
        }
    }

    @Test
    void markRunningAndFinishGuardOnPreviousStatus() throws Exception {
        try (var db = new JooqMockDatabase()) {
            var repository = new AiMigrationVerifyRepository(db.dsl(), mapper);
            var verifyRunId = UUID.randomUUID();

            db.enqueueRows(1);
            repository.markRunning(verifyRunId);
            var running = db.lastExecution();
            assertThat(running.normalizedSql()).contains("update", "ai_migration_verify_runs")
                    .contains("started_at").contains("in (?, ?)");
            // 首次 PENDING→RUNNING + 重试复活 FAILED→RUNNING（Task 3 fix round 1）
            assertThat(running.bindings()).contains("RUNNING", verifyRunId, "PENDING", "FAILED");

            db.enqueueRows(1);
            repository.finish(verifyRunId, "SUCCEEDED", java.util.Map.of("rounds", 1));
            var finish = db.lastExecution();
            assertThat(finish.normalizedSql()).contains("finished_at", "summary");
            // finish 的 RUNNING 守卫保留不动：只收敛 RUNNING，不竞写其他状态
            assertThat(finish.bindings()).contains("SUCCEEDED", verifyRunId, "RUNNING");
            db.verifyComplete();
        }
    }

    @Test
    void listAndFindMapRowsToViews() throws Exception {
        try (var db = new JooqMockDatabase()) {
            var repository = new AiMigrationVerifyRepository(db.dsl(), mapper);
            var verifyRunId = UUID.randomUUID();
            var taskId = UUID.randomUUID();
            var fields = AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.fields();
            var byName = new java.util.HashMap<Field<?>, Object>();
            byName.put(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.ID, verifyRunId);
            byName.put(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.PROJECT_ID, projectId);
            byName.put(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.TASK_ID, taskId);
            byName.put(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.MIGRATION_RUN_ID, migrationRunId);
            byName.put(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.STATUS, "RUNNING");
            byName.put(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.SUMMARY,
                    org.jooq.JSONB.jsonb("{\"rounds\":2}"));
            var allFields = fields;
            var values = new Object[allFields.length];
            for (int i = 0; i < allFields.length; i++) {
                values[i] = byName.get(allFields[i]);
            }
            db.enqueueResult(db.result(allFields, values));
            db.enqueueResult(db.result(allFields, values));

            var found = repository.findRun(verifyRunId).orElseThrow();
            assertThat(found.id()).isEqualTo(verifyRunId);
            assertThat(found.taskId()).isEqualTo(taskId);
            assertThat(found.migrationRunId()).isEqualTo(migrationRunId);
            assertThat(found.status()).isEqualTo("RUNNING");
            assertThat(found.summary()).containsEntry("rounds", 2);
            assertThat(repository.listByMigrationRun(migrationRunId)).hasSize(1);
            db.verifyComplete();
        }
    }

    @Test
    void findByTaskIdReturnsEmptyWhenNoRow() throws Exception {
        try (var db = new JooqMockDatabase()) {
            var repository = new AiMigrationVerifyRepository(db.dsl(), mapper);
            db.enqueueResult(db.result(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.fields()));

            assertThat(repository.findByTaskId(UUID.randomUUID())).isEmpty();
            var execution = db.lastExecution();
            assertThat(execution.normalizedSql()).contains("ai_migration_verify_runs.task_id = cast(? as uuid)");
            db.verifyComplete();
        }
    }

    @Test
    void createRunThrowsWhenReturningRowMissing() throws Exception {
        try (var db = new JooqMockDatabase()) {
            var repository = new AiMigrationVerifyRepository(db.dsl(), mapper);
            // returning().fetchOne() 无行（并发删除等）：防御性抛 DataAccessException，不返回 null id
            db.enqueueResult(db.result(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.fields()));

            org.assertj.core.api.Assertions.assertThatThrownBy(
                            () -> repository.createRun(UUID.randomUUID(), projectId, migrationRunId, UUID.randomUUID()))
                    .isInstanceOf(org.jooq.exception.DataAccessException.class)
                    .hasMessageContaining("AI_MIGRATION_VERIFY_RUN_CREATE_FAILED");
            db.verifyComplete();
        }
    }

    @Test
    void summaryJsonbEdgeShapesMapToEmptyMap() throws Exception {
        try (var db = new JooqMockDatabase()) {
            var repository = new AiMigrationVerifyRepository(db.dsl(), mapper);
            var fields = AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.fields();
            // summary 三种退化形态：null / 空 JSONB / 坏 JSON —— fromJsonb 全部回 Map.of() 不抛
            Object[] noSummary = rowWithSummary(fields, null);
            Object[] blankSummary = rowWithSummary(fields, org.jooq.JSONB.jsonb(""));
            Object[] badSummary = rowWithSummary(fields, org.jooq.JSONB.jsonb("{not-json"));

            db.enqueueResult(db.result(fields, noSummary));
            db.enqueueResult(db.result(fields, blankSummary));
            db.enqueueResult(db.result(fields, badSummary));

            assertThat(repository.findRun(UUID.randomUUID()).orElseThrow().summary()).isEmpty();
            assertThat(repository.findRun(UUID.randomUUID()).orElseThrow().summary()).isEmpty();
            assertThat(repository.findRun(UUID.randomUUID()).orElseThrow().summary()).isEmpty();
            db.verifyComplete();
        }
    }

    /** 组一行全字段值：非 summary 字段填合法占位，summary 用指定值（测 fromJsonb 各分支）。 */
    private Object[] rowWithSummary(Field<?>[] fields, Object summary) {
        var byName = new java.util.HashMap<Field<?>, Object>();
        byName.put(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.ID, UUID.randomUUID());
        byName.put(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.PROJECT_ID, projectId);
        byName.put(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.TASK_ID, UUID.randomUUID());
        byName.put(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.MIGRATION_RUN_ID, migrationRunId);
        byName.put(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.STATUS, "FAILED");
        if (summary != null) {
            byName.put(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.SUMMARY, summary);
        }
        var values = new Object[fields.length];
        for (int i = 0; i < fields.length; i++) {
            values[i] = byName.get(fields[i]);
        }
        return values;
    }
}
