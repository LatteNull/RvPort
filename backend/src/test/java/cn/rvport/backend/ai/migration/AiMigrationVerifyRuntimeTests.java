package cn.rvport.backend.ai.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.rvport.backend.agentruntime.AgentModelRuntimeConfig;
import cn.rvport.backend.ai.migration.executor.AiMigrationExecutorProperties;
import cn.rvport.backend.ai.migration.executor.ExecutorContainerResult;
import cn.rvport.backend.ai.migration.executor.ExecutorContainerService;
import cn.rvport.backend.codexprovider.CodexProviderResolvedConfig;
import cn.rvport.backend.codexprovider.CodexProviderType;
import cn.rvport.backend.codexprovider.CodexProviderWireApi;
import cn.rvport.backend.jooq.tables.records.AgentRuntimesRecord;
import cn.rvport.backend.jooq.tables.records.ModelProfilesRecord;
import cn.rvport.backend.modelprofile.ModelProfileService;
import cn.rvport.backend.modelprofile.ModelProfileStage;
import cn.rvport.backend.task.TaskErrorCode;
import cn.rvport.backend.task.TaskExecutionException;
import cn.rvport.backend.task.TaskStatus;
import cn.rvport.backend.task.TaskView;
import cn.rvport.backend.worker.TaskExecutionContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * 构建验证运行时（AI_MIGRATION_VERIFY）：迁移 run 状态校验、技能环境注入、
 * 提示词落盘与 output/verify 隔离挂载、DONE 合同判定与 finish 回写。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AiMigrationVerifyRuntimeTests {

    /** T1 实测产物样例（rvport-verify-e2e case-t1，status=PASS）。 */
    private static final String T1_VERIFY_RESULT = """
            {
              "status": "PASS",
              "partial": false,
              "targets": [
                {
                  "name": "rc_mix",
                  "entries": ["/app/source/src/rc_mix.c:1-11"],
                  "pathMode": "BENCHMARK_MISS",
                  "status": "PASS",
                  "caseStats": { "total": 6, "passed": 6, "failed": 0, "skipped": 0 },
                  "coverage": { "line": 100.0, "branch": 100.0 },
                  "artifacts": ["test/rc_mix/report.md", "test/rc_mix/coverage.txt", "test/rc_mix/run.log"],
                  "reflow": { "repaired": false, "reason": "", "files": [], "rounds": 0 }
                }
              ],
              "skipped": [],
              "scanResultUpdated": true
            }
            """;

    @Mock AiMigrationVerifyRepository verifyRepository;
    @Mock AiMigrationRepository migrationRepository;
    @Mock ModelProfileService models;
    @Mock ExecutorContainerService containers;
    @Mock TaskExecutionContext context;

    @TempDir
    Path workspaceRoot;

    /** 产物入库 mock：Runtime 层只钉接线与终态次序，入库参数断言由 AiMigrationVerifyArtifactsTests 承担。 */
    final cn.rvport.backend.artifact.StoredArtifactService artifactStorage =
            org.mockito.Mockito.mock(cn.rvport.backend.artifact.StoredArtifactService.class);
    final cn.rvport.backend.artifact.StoredArtifactRepository artifactRepository =
            org.mockito.Mockito.mock(cn.rvport.backend.artifact.StoredArtifactRepository.class);

    final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    final UUID projectId = UUID.randomUUID();
    final UUID migrationRunId = UUID.randomUUID();
    final UUID verifyRunId = UUID.randomUUID();
    final UUID taskId = UUID.randomUUID();
    final UUID actor = UUID.randomUUID();
    final UUID attemptId = UUID.randomUUID();

    AiMigrationVerifyRuntime runtime;
    AiMigrationVerifyRunView verifyRun;
    AiMigrationRunView succeededRun;

    @BeforeEach
    void setUp() {
        when(artifactStorage.storeImmutable(any(), any())).thenAnswer(invocation -> {
            var command = (cn.rvport.backend.artifact.StoredArtifactCreateCommand) invocation.getArgument(0);
            return new cn.rvport.backend.artifact.StoredArtifactView(UUID.randomUUID(), command.projectId(),
                    command.taskId(), command.ownerType(), command.ownerId(), command.artifactType(),
                    "bucket", "object", command.contentType(), command.content().length, "sha256",
                    new java.util.LinkedHashMap<String, Object>(command.summary()), null);
        });
        // 真实 AiMigrationExecutorProperties（container 模式，workspaceRoot=临时目录，宿主根缺省同根）
        var props = AiMigrationExecutorProperties.forMode("container", workspaceRoot.toString(), null);
        runtime = new AiMigrationVerifyRuntime(verifyRepository, migrationRepository,
                new AiMigrationWorkspaceGateway(props), models, props, containers,
                new AiMigrationVerifyArtifacts(artifactStorage, artifactRepository), mapper);
        verifyRun = new AiMigrationVerifyRunView(verifyRunId, projectId, taskId, migrationRunId, "PENDING",
                Map.of(), OffsetDateTime.now(), null, null);
        succeededRun = new AiMigrationRunView(migrationRunId, projectId, UUID.randomUUID(), null,
                UUID.randomUUID(), "SUCCEEDED", Map.of(), 0, 0, 0, 0, null, null,
                OffsetDateTime.now(), null, null);
        var task = new TaskView(taskId, projectId, "AI_MIGRATION_VERIFY", TaskStatus.RUNNING, 0, null, actor,
                null, null, null, null, 3600, null, null, 0);
        when(context.task()).thenReturn(task);
        when(context.attemptId()).thenReturn(attemptId);
        doAnswer(invocation -> ((Supplier<?>) invocation.getArgument(0)).get())
                .when(context).publish(any(Supplier.class));
        when(models.resolveAgentForStage(eq(ModelProfileStage.AI_MIGRATION), eq(actor))).thenReturn(config());
    }

    private AgentModelRuntimeConfig config() {
        var managed = new AgentRuntimesRecord();
        managed.setId(UUID.randomUUID());
        managed.setAgentType("OPENCODE");
        var profile = new ModelProfilesRecord();
        profile.setId(UUID.randomUUID());
        profile.setOwnerUserId(actor);
        return new AgentModelRuntimeConfig(managed, profile, new CodexProviderResolvedConfig(true, "opencode",
                CodexProviderType.OPENAI_COMPATIBLE, "http://mock.invalid/v1", "fixture-model",
                CodexProviderWireApi.CHAT, "fake-key", 10, 1800));
    }

    private AiMigrationVerifyInput input() {
        return new AiMigrationVerifyInput(projectId, verifyRunId, migrationRunId);
    }

    /** 容器执行成功剧本：写 T1 样例 verify_result.json，返回 DONE 合同行。 */
    private void stubContainerSuccess() throws IOException, InterruptedException {
        when(containers.executeAttempt(eq(taskId), any(Path.class), any(Path.class), any(), any(), any(),
                eq(attemptId), any(Path.class), any(), any(Path.class))).thenAnswer(invocation -> {
            Path ws = invocation.getArgument(1);
            Files.createDirectories(ws.resolve("output").resolve("verify"));
            Files.writeString(ws.resolve("output/verify/verify_result.json"), T1_VERIFY_RESULT, StandardCharsets.UTF_8);
            return new ExecutorContainerResult(0, false, "pi events...\nDONE", "", "pi events...\nDONE");
        });
    }

    @Test
    void verifyRejectsMigrationRunNotSucceeded() {
        when(verifyRepository.findByTaskId(taskId)).thenReturn(Optional.of(verifyRun));
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(runWithStatus("RUNNING")));

        assertThatThrownBy(() -> runtime.verify(input(), context))
                .isInstanceOfSatisfying(TaskExecutionException.class,
                        ex -> assertThat(ex.errorCode()).isEqualTo("AI_MIGRATION_VERIFY_RUN_NOT_SUCCEEDED"));
        // 运行状态必须原样保留（PENDING），终态收敛交给任务框架兜底
        verify(verifyRepository, never()).finish(any(UUID.class), any(), any());
    }

    @Test
    void verifyInjectsSkillPathEnvironment() throws Exception {
        when(verifyRepository.findByTaskId(taskId)).thenReturn(Optional.of(verifyRun));
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(succeededRun));
        stubContainerSuccess();

        runtime.verify(input(), context);

        @SuppressWarnings({"unchecked", "rawtypes"})
        ArgumentCaptor<Map<String, String>> envCaptor = ArgumentCaptor.forClass((Class) Map.class);
        ArgumentCaptor<Path> logPathCaptor = ArgumentCaptor.forClass(Path.class);
        ArgumentCaptor<Path> outputCaptor = ArgumentCaptor.forClass(Path.class);
        verify(containers).executeAttempt(eq(taskId), any(Path.class), any(Path.class), envCaptor.capture(),
                any(), any(), eq(attemptId), logPathCaptor.capture(), any(), outputCaptor.capture());
        // 技能切换：AI_MIGRATION_SKILL_PATH 指向 riscv-verify，凭据三键来自用户模型配置
        assertThat(envCaptor.getValue())
                .containsEntry("AI_MIGRATION_SKILL_PATH", "/root/.pi/agent/skills/riscv-verify")
                .containsEntry("MODEL", "fixture-model")
                .containsEntry("API_KEY", "fake-key")
                .containsEntry("BASE_URL", "http://mock.invalid/v1");
        // executor.log 与迁移产物隔离：落 output/verify/ 子目录
        assertThat(logPathCaptor.getValue().toString()).contains("output").contains("verify").contains("executor.log");
        // /app/output 的 bind 源指向 output/verify 子目录的宿主换算路径
        assertThat(outputCaptor.getValue()).isEqualTo(workspaceRoot.resolve("runs")
                .resolve(migrationRunId.toString()).resolve("output").resolve("verify"));
        verify(verifyRepository).markRunning(verifyRunId);
        verify(verifyRepository).finish(eq(verifyRunId), eq("SUCCEEDED"), any());
    }

    @Test
    void verifyWritesPromptFileAndIsolatesOutputDirectory() throws Exception {
        // 造假迁移 run 仓库（git 模式 cleanup 白名单：.git/source/input + scan_result.json）
        Path repo = workspaceRoot.resolve("runs").resolve(migrationRunId.toString());
        Files.createDirectories(repo.resolve(".git"));
        Files.createDirectories(repo.resolve("source"));
        Files.createDirectories(repo.resolve("input"));
        Files.writeString(repo.resolve("input/scan_result.json"), "{}");
        when(verifyRepository.findByTaskId(taskId)).thenReturn(Optional.of(verifyRun));
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(succeededRun));
        stubContainerSuccess();

        runtime.verify(input(), context);

        // 平台指令落在 workspace 根（与迁移 .prompt.txt 同位复用）
        assertThat(Files.readString(repo.resolve(".prompt.txt"), StandardCharsets.UTF_8)).contains("平台运行模式");
        // output/verify 隔离子目录已建
        assertThat(Files.isDirectory(repo.resolve("output").resolve("verify"))).isTrue();
    }

    @Test
    void verifyFinishSucceededOnDoneContract() throws Exception {
        when(verifyRepository.findByTaskId(taskId)).thenReturn(Optional.of(verifyRun));
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(succeededRun));
        // 预置 T1 实测产物样例（status=PASS）
        Path repo = workspaceRoot.resolve("runs").resolve(migrationRunId.toString());
        Files.createDirectories(repo.resolve("output").resolve("verify"));
        Files.writeString(repo.resolve("output/verify/verify_result.json"), T1_VERIFY_RESULT, StandardCharsets.UTF_8);
        when(containers.executeAttempt(eq(taskId), any(Path.class), any(Path.class), any(), any(), any(),
                eq(attemptId), any(Path.class), any(), any(Path.class)))
                .thenReturn(new ExecutorContainerResult(0, false, "pi events...\nDONE", "", "pi events...\nDONE"));

        runtime.verify(input(), context);

        @SuppressWarnings({"unchecked", "rawtypes"})
        ArgumentCaptor<Map<String, Object>> summaryCaptor = ArgumentCaptor.forClass((Class) Map.class);
        verify(verifyRepository).finish(eq(verifyRunId), eq("SUCCEEDED"), summaryCaptor.capture());
        // Verdict 驱动（Task 4）：summary 承载判定结论 + 用例统计聚合
        assertThat(summaryCaptor.getValue())
                .containsEntry("verifyStatus", "PASS")
                .containsEntry("verifyPartial", false)
                .containsEntry("targetCount", 1)
                .containsEntry("passedCases", 6)
                .containsEntry("failedCases", 0)
                .containsEntry("skippedCases", 0)
                .containsEntry("reportSkipped", true) // 未造假 test/ 报告目录 → 跳过记录进 summary
                .doesNotContainKey("roundsExceeded");
    }

    @Test
    void verifyFinishFailedAndThrowsOnFailContractLine() throws Exception {
        when(verifyRepository.findByTaskId(taskId)).thenReturn(Optional.of(verifyRun));
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(succeededRun));
        when(containers.executeAttempt(eq(taskId), any(Path.class), any(Path.class), any(), any(), any(),
                eq(attemptId), any(Path.class), any(), any(Path.class)))
                .thenReturn(new ExecutorContainerResult(0, false, "pi events...\nFAIL: SCAN_RESULT_MISSING", "",
                        "pi events...\nFAIL: SCAN_RESULT_MISSING"));

        assertThatThrownBy(() -> runtime.verify(input(), context))
                .isInstanceOfSatisfying(TaskExecutionException.class,
                        // Verdict 驱动（Task 4）：errorCode 是规范化注册常量，合同行原文只进 summary
                        ex -> assertThat(ex.errorCode()).isEqualTo("AI_MIGRATION_VERIFY_OUTPUT_INVALID"));
        // 失败先落 FAILED 终态：finalLine 与 failureReason 原文进 summary
        @SuppressWarnings({"unchecked", "rawtypes"})
        ArgumentCaptor<Map<String, Object>> summaryCaptor = ArgumentCaptor.forClass((Class) Map.class);
        verify(verifyRepository).finish(eq(verifyRunId), eq("FAILED"), summaryCaptor.capture());
        assertThat(summaryCaptor.getValue())
                .containsEntry("finalLine", "FAIL: SCAN_RESULT_MISSING")
                .containsEntry("failureReason", "FAIL: SCAN_RESULT_MISSING");
    }

    @Test
    void verifyFinishFailedOnDoneWithoutParseableResultFile() throws Exception {
        when(verifyRepository.findByTaskId(taskId)).thenReturn(Optional.of(verifyRun));
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(succeededRun));
        // DONE 合同行但 verify_result.json 缺失且容器正常退出 → OUTPUT_INVALID（不可重试语义）
        when(containers.executeAttempt(eq(taskId), any(Path.class), any(Path.class), any(), any(), any(),
                eq(attemptId), any(Path.class), any(), any(Path.class)))
                .thenReturn(new ExecutorContainerResult(0, false, "DONE", "", "DONE"));

        assertThatThrownBy(() -> runtime.verify(input(), context))
                .isInstanceOfSatisfying(TaskExecutionException.class,
                        ex -> assertThat(ex.errorCode()).isEqualTo("AI_MIGRATION_VERIFY_OUTPUT_INVALID"));
        verify(verifyRepository).finish(eq(verifyRunId), eq("FAILED"), any());
        verify(verifyRepository, never()).finish(eq(verifyRunId), eq("SUCCEEDED"), any());
    }

    @Test
    void verifyRetryRevivesFailedRunAndFinishesSucceeded() throws Exception {
        // 上次 attempt 可重试失败（如 INTERRUPTED）已把 run 落 FAILED；任务重试再入 verify。
        // Runtime 不按 run.status() 拒斥（守卫语义在 repository：markRunning FAILED→RUNNING 复活，
        // finish 的 RUNNING 守卫保持生效）——本用例钉住 Runtime 侧不额外过滤，复活链路畅通。
        var failedRun = new AiMigrationVerifyRunView(verifyRunId, projectId, taskId, migrationRunId, "FAILED",
                new java.util.LinkedHashMap<>(Map.of("failureReason", "AI_MIGRATION_VERIFY_INTERRUPTED")),
                OffsetDateTime.now(), OffsetDateTime.now(), OffsetDateTime.now());
        when(verifyRepository.findByTaskId(taskId)).thenReturn(Optional.of(failedRun));
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(succeededRun));
        stubContainerSuccess();

        runtime.verify(input(), context);

        verify(verifyRepository).markRunning(verifyRunId);
        @SuppressWarnings({"unchecked", "rawtypes"})
        ArgumentCaptor<Map<String, Object>> summaryCaptor = ArgumentCaptor.forClass((Class) Map.class);
        verify(verifyRepository).finish(eq(verifyRunId), eq("SUCCEEDED"), summaryCaptor.capture());
        assertThat(summaryCaptor.getValue()).containsEntry("verifyStatus", "PASS");
    }

    @Test
    void verifyRetryPurgesStaleArtifactsBeforeRestoringOnRevival() throws Exception {
        // review Important：attempt1 部分入库（VERIFY_REPORT_V1 残留）→ run FAILED → 复活重跑；
        // 入库前必须清旧行，否则重写后的 tar 字节变化让 storeImmutable 每次抛
        // ARTIFACT_VERSION_CONFLICT，复活路径被入库层废掉。
        var failedRun = new AiMigrationVerifyRunView(verifyRunId, projectId, taskId, migrationRunId, "FAILED",
                new java.util.LinkedHashMap<>(Map.of("failureReason", "AI_MIGRATION_VERIFY_INTERRUPTED")),
                OffsetDateTime.now(), OffsetDateTime.now(), OffsetDateTime.now());
        when(verifyRepository.findByTaskId(taskId)).thenReturn(Optional.of(failedRun));
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(succeededRun));
        Path repo = workspaceRoot.resolve("runs").resolve(migrationRunId.toString());
        Files.createDirectories(repo.resolve("output").resolve("verify"));
        // 残留产物：上次 attempt 已存 VERIFY_REPORT_V1（sha256 与本次将存的不同）
        org.mockito.Mockito.when(artifactRepository.listByOwner(
                cn.rvport.backend.artifact.StoredArtifactOwnerType.AI_MIGRATION, verifyRunId))
                .thenReturn(List.of(new cn.rvport.backend.artifact.StoredArtifactView(UUID.randomUUID(),
                        projectId, taskId, cn.rvport.backend.artifact.StoredArtifactOwnerType.AI_MIGRATION,
                        verifyRunId, "VERIFY_REPORT_V1", "bucket", "old-object", "application/gzip",
                        1, "stale-sha", Map.of(), null)));
        stubContainerSuccess();
        // 容器剧本补齐三产物（同 verifyStoresAllThreeArtifacts 用例）
        Files.writeString(repo.resolve("output/verify/verify_result.json"), T1_VERIFY_RESULT,
                StandardCharsets.UTF_8);
        Files.writeString(repo.resolve("output/verify/scan_result.json"), "{\"status\":\"DONE\"}",
                StandardCharsets.UTF_8);
        Files.createDirectories(repo.resolve("output/verify/test/t1"));
        Files.writeString(repo.resolve("output/verify/test/t1/report.md"), "# t1\n", StandardCharsets.UTF_8);

        runtime.verify(input(), context);

        // 复活链：purge（清 VERIFY_REPORT_V1 旧行）在 storeImmutable 之前 → 无内容冲突，三产物齐
        org.mockito.InOrder inOrder = org.mockito.Mockito.inOrder(artifactRepository, artifactStorage);
        inOrder.verify(artifactRepository).deleteByOwner(
                cn.rvport.backend.artifact.StoredArtifactOwnerType.AI_MIGRATION, verifyRunId);
        inOrder.verify(artifactStorage, org.mockito.Mockito.times(3)).storeImmutable(any(), any());
        verify(verifyRepository).markRunning(verifyRunId);
        @SuppressWarnings({"unchecked", "rawtypes"})
        ArgumentCaptor<Map<String, Object>> summaryCaptor = ArgumentCaptor.forClass((Class) Map.class);
        verify(verifyRepository).finish(eq(verifyRunId), eq("SUCCEEDED"), summaryCaptor.capture());
        assertThat(summaryCaptor.getValue()).containsEntry("verifyStatus", "PASS");
    }

    @Test
    void verifyFailsWhenArtifactStorageFails() throws Exception {
        // 产物入库失败 → SUCCEEDED 不落库（先入库后 finish），异常经统一失败链落 FAILED 再抛
        var failingStorage = org.mockito.Mockito.mock(cn.rvport.backend.artifact.StoredArtifactService.class);
        // storeImmutable 不声明受检异常，改用 Answer 抛 IOException（调用侧 store() 声明 throws IOException）
        org.mockito.Mockito.when(failingStorage.storeImmutable(any(), any()))
                .thenAnswer(invocation -> {
                    throw new java.io.IOException("storage unavailable");
                });
        var props = AiMigrationExecutorProperties.forMode("container", workspaceRoot.toString(), null);
        var failingRuntime = new AiMigrationVerifyRuntime(verifyRepository, migrationRepository,
                new AiMigrationWorkspaceGateway(props), models, props, containers,
                new AiMigrationVerifyArtifacts(failingStorage, artifactRepository), mapper);
        Path repo = workspaceRoot.resolve("runs").resolve(migrationRunId.toString());
        Files.createDirectories(repo.resolve("output").resolve("verify"));
        Files.writeString(repo.resolve("output/verify/verify_result.json"), T1_VERIFY_RESULT, StandardCharsets.UTF_8);
        when(verifyRepository.findByTaskId(taskId)).thenReturn(Optional.of(verifyRun));
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(succeededRun));
        when(containers.executeAttempt(eq(taskId), any(Path.class), any(Path.class), any(), any(), any(),
                eq(attemptId), any(Path.class), any(), any(Path.class)))
                .thenReturn(new ExecutorContainerResult(0, false, "DONE", "", "DONE"));

        assertThatThrownBy(() -> failingRuntime.verify(input(), context))
                .isInstanceOfSatisfying(TaskExecutionException.class,
                        ex -> assertThat(ex.errorCode()).isEqualTo(TaskErrorCode.HANDLER_FAILED));
        verify(verifyRepository, never()).finish(eq(verifyRunId), eq("SUCCEEDED"), any());
        verify(verifyRepository).finish(eq(verifyRunId), eq("FAILED"), any());
    }

    private AiMigrationRunView runWithStatus(String status) {
        return new AiMigrationRunView(migrationRunId, projectId, UUID.randomUUID(), null,
                UUID.randomUUID(), status, Map.of(), 0, 0, 0, 0, null, null,
                OffsetDateTime.now(), null, null);
    }
}
