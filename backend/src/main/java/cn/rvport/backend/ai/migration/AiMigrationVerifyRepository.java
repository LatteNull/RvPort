package cn.rvport.backend.ai.migration;

import cn.rvport.backend.jooq.tables.AiMigrationVerifyRuns;
import cn.rvport.backend.jooq.tables.Tasks;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.exception.DataAccessException;
import org.springframework.stereotype.Repository;

@Repository
public class AiMigrationVerifyRepository {

    private final DSLContext dsl;
    private final ObjectMapper mapper;

    public AiMigrationVerifyRepository(DSLContext dsl, ObjectMapper mapper) {
        this.dsl = dsl;
        this.mapper = mapper;
    }

    /** 以调用方预先生成的 verifyRunId 创建运行记录（verifyRunId 先于任务创建生成并写入任务输入）。 */
    public UUID createRun(UUID verifyRunId, UUID projectId, UUID migrationRunId, UUID taskId) {
        var record = dsl.insertInto(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS)
                .set(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.ID, verifyRunId)
                .set(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.PROJECT_ID, projectId)
                .set(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.TASK_ID, taskId)
                .set(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.MIGRATION_RUN_ID, migrationRunId)
                .set(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.STATUS, "PENDING")
                .returning(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.ID)
                .fetchOne();
        if (record == null) {
            throw new DataAccessException("AI_MIGRATION_VERIFY_RUN_CREATE_FAILED");
        }
        return record.getId();
    }

    /**
     * PENDING→RUNNING 首次启动；FAILED→RUNNING 重试复活（Task 3 fix：可重试失败后任务重试
     * 再入 verify 时，run 已被上次 attempt 落 FAILED——守卫不放行 FAILED 则 run 永久停在
     * FAILED 而任务终态 SUCCEEDED，domain 行与任务状态矛盾）。
     *
     * <p>与终态收敛（TaskDomainFinalization）的交互：finalize 只把 PENDING/QUEUED/RUNNING 行
     * 写成任务终态，永不触碰 FAILED 行，故放宽不会把 finalize 的终态拉回 RUNNING；反向竞态
     * （旧 attempt 的 finalize 把重试新起的 RUNNING 行改回终态）被任务行状态机关闭——
     * reconcile 先 candidates（只取 FAILED/CANCELLED/TIMEOUT/SUCCEEDED 任务）后 lockById
     * （forUpdate 重读当前行），retryOrFail 的 markRetry 已把任务置回 QUEUED，锁定的 task
     * 视图即 QUEUED，finish(task) 的终态门槛直接返回 0。
     *
     * <p>副作用：started_at 无条件覆写为当前时间——重试复活（FAILED→RUNNING）时 started_at
     * 从上次 attempt 的启动时间刷新为本次的，跨 attempt 的总耗时口径因此以最后一次运行为准。
     */
    public void markRunning(UUID verifyRunId) {
        dsl.update(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS)
                .set(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.STATUS, "RUNNING")
                .set(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.STARTED_AT,
                        org.jooq.impl.DSL.currentOffsetDateTime())
                .where(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.ID.eq(verifyRunId)
                        .and(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.STATUS.in("PENDING", "FAILED")))
                .execute();
    }

    public void finish(UUID verifyRunId, String status, Map<String, Object> summary) {
        dsl.update(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS)
                .set(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.STATUS, status)
                .set(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.SUMMARY, toJsonb(summary))
                .set(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.FINISHED_AT,
                        org.jooq.impl.DSL.currentOffsetDateTime())
                .where(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.ID.eq(verifyRunId)
                        .and(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.STATUS.eq("RUNNING")))
                .execute();
    }

    public Optional<AiMigrationVerifyRunView> findRun(UUID verifyRunId) {
        return dsl.selectFrom(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS)
                .where(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.ID.eq(verifyRunId))
                .fetch()
                .stream().findFirst()
                .map(this::toView);
    }

    public Optional<AiMigrationVerifyRunView> findByTaskId(UUID taskId) {
        return dsl.selectFrom(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS)
                .where(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.TASK_ID.eq(taskId))
                .fetch()
                .stream().findFirst()
                .map(this::toView);
    }

    public List<AiMigrationVerifyRunView> listByMigrationRun(UUID migrationRunId) {
        return dsl.selectFrom(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS)
                .where(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.MIGRATION_RUN_ID.eq(migrationRunId))
                .orderBy(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.CREATED_AT.desc())
                .fetch()
                .map(this::toView);
    }

    /**
     * 同一迁移 run 是否已有进行中的验证（单飞行不变量，spec §5.4）。
     *
     * <p>OR 形态的双向防并发：verify run 处于 PENDING/RUNNING（正在执行），或其关联任务
     * 仍活跃（PENDING/QUEUED/RUNNING——含可重试失败后 run=FAILED 而任务=QUEUED 等重投的
     * 窗口，此时 markRunning 复活会让旧任务与新发起的第二条验证并发写同一
     * runs/{id}/output/verify），都判活跃拒绝重复发起。
     *
     * <p>防幽灵语义保留：任务已终态（取消/终态失败且无重投）而 VerifyRuntime 尚未回写
     * 运行状态时，PENDING/FAILED 行不永久锁死后续发起（终态+终态 → 两条件都不满足 → 不活跃；
     * 任务终态收敛由 TaskDomainFinalizationRepository 兜底，但收敛不实时且 scheduler 可关闭）。
     */
    public boolean hasActiveByMigrationRun(UUID migrationRunId) {
        return dsl.fetchCount(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS
                .join(Tasks.TASKS).on(Tasks.TASKS.ID.eq(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.TASK_ID))
                .where(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.MIGRATION_RUN_ID.eq(migrationRunId)
                        .and(AiMigrationVerifyRuns.AI_MIGRATION_VERIFY_RUNS.STATUS.in("PENDING", "RUNNING")
                                .or(Tasks.TASKS.STATUS.in("PENDING", "QUEUED", "RUNNING"))))) > 0;
    }

    private AiMigrationVerifyRunView toView(cn.rvport.backend.jooq.tables.records.AiMigrationVerifyRunsRecord record) {
        return new AiMigrationVerifyRunView(
                record.getId(),
                record.getProjectId(),
                record.getTaskId(),
                record.getMigrationRunId(),
                record.getStatus(),
                fromJsonb(record.getSummary()),
                record.getCreatedAt(),
                record.getStartedAt(),
                record.getFinishedAt());
    }

    private org.jooq.JSONB toJsonb(Map<String, Object> summary) {
        try {
            return org.jooq.JSONB.jsonb(mapper.writeValueAsString(summary == null ? Map.of() : summary));
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalArgumentException("AI_MIGRATION_VERIFY_SUMMARY_INVALID", ex);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> fromJsonb(org.jooq.JSONB value) {
        if (value == null || value.data() == null || value.data().isBlank()) {
            return Map.of();
        }
        try {
            return mapper.readValue(value.data(), Map.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            return Map.of();
        }
    }
}
