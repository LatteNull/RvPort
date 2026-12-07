package cn.rvport.backend.ai.migration.executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * 执行器包护栏分支补钉（Task 7 覆盖率门禁）：独立文件避免动并行 WIP 触碰过的测试。
 * 覆盖 ExecutorContainerService 的 attempt 命名/孤儿预清理/kill 容器存在性分支、
 * ProcessDockerCli.runQuiet 的真实子进程路径、ExecutorOrphanRecovery 的坏 UUID/坏类型防御、
 * ExecutorContainerCommandFactory 的 output 覆盖挂载与两处路径注入护栏。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ExecutorContainerGuardTests {

    static final UUID TASK = UUID.fromString("11111111-2222-3333-4444-555555555555");
    static final UUID ATTEMPT = UUID.fromString("99999999-8888-7777-6666-555555555555");

    @Mock ExecutorContainerService.DockerCli cli;

    @TempDir
    Path workspace;

    /** 可配置 ownsContainer 的具体 stub：正常完成路径（waitFor=true + exit 0），只记录命令。 */
    static final class FinishingCli implements ExecutorContainerService.DockerCli {
        final List<List<String>> commands = new ArrayList<>();
        boolean containerPresent = true;

        @Override public boolean ownsContainer(String name) { return containerPresent; }

        @Override
        public ProcessHandle start(List<String> command) {
            commands.add(command);
            return new ProcessHandle() {
                @Override
                public boolean waitFor(Duration timeout, StringBuilder stdout, StringBuilder stderr) {
                    stdout.append("DONE\n");
                    return true;
                }

                @Override
                public int exitValue() { return 0; }
            };
        }

        @Override
        public ProcessHandle start(List<String> command, java.util.function.Consumer<String> lineSink) {
            return start(command);
        }

        @Override
        public void runQuiet(List<String> command) { commands.add(command); }

        List<String> rmCommand(String name) {
            return List.of("docker", "rm", "-f", name);
        }

        boolean rmIssued(String name) {
            return commands.contains(rmCommand(name));
        }

        boolean killIssued(String name) {
            return commands.contains(List.of("docker", "kill", name));
        }
    }

    @Test
    void executeAttemptSuffixesAttemptIdAndPreservesOrphanCleanup() throws Exception {
        // attemptId != taskId：容器名带 -attemptId 后缀；public 入口的 ownsContainer=true
        // 预清理触发 rm（private 复检同一 stub 返回 true 不再细分）
        FinishingCli finishing = new FinishingCli();
        var service = new ExecutorContainerService(
                new ExecutorContainerProperties(null, Duration.ofMinutes(1)), finishing);
        String suffixed = ExecutorContainerCommandFactory.containerName(TASK) + "-" + ATTEMPT;

        var result = service.executeAttempt(TASK, Path.of("/tmp/ws"), Path.of("/tmp/ws"), Map.of(),
                ExecutorContainerService.CancellationToken.none(), null, ATTEMPT, null, null, null);

        assertThat(result.succeeded()).isTrue();
        assertThat(result.stdout()).contains("DONE");
        assertThat(finishing.rmIssued(suffixed)).isTrue();
    }

    @Test
    void executeAttemptWithoutAttemptSuffixWhenIdsEqual() throws Exception {
        // attemptId == taskId：容器名无后缀（attemptId.equals(taskId) true 分支）；无残留则无 rm
        FinishingCli finishing = new FinishingCli();
        finishing.containerPresent = false;
        var service = new ExecutorContainerService(
                new ExecutorContainerProperties(null, Duration.ofMinutes(1)), finishing);

        var result = service.executeAttempt(TASK, Path.of("/tmp/ws"), Path.of("/tmp/ws"), Map.of(),
                ExecutorContainerService.CancellationToken.none(), null, TASK, null, null, null);

        assertThat(result.exitCode()).isZero();
        String plain = ExecutorContainerCommandFactory.containerName(TASK);
        assertThat(finishing.rmIssued(plain)).isFalse();
        assertThat(finishing.killIssued(plain)).isFalse();
    }

    @Test
    void cancellationKillSkipsKillCommandWhenContainerAlreadyGone() throws Exception {
        // killOnce 里 ownsContainer=false：kill 信号触发时只 abort 进程，不下发 docker kill
        //（ownsContainer false 分支，对比主干用例的 true 路径）
        FinishingCli finishing = new FinishingCli();
        finishing.containerPresent = false;
        // 120ms 后放行的取消 token：killer 线程在容器已消失的状态下触发 killOnce
        ExecutorContainerService.CancellationToken lateCancel = () -> Thread.sleep(120);
        var service = new ExecutorContainerService(
                new ExecutorContainerProperties(null, Duration.ofMinutes(5)), finishing);
        String plain = ExecutorContainerCommandFactory.containerName(TASK);

        var result = service.executeAttempt(TASK, Path.of("/tmp/ws"), Path.of("/tmp/ws"), Map.of(),
                lateCancel, registration -> { }, TASK, null, null, null);

        assertThat(result.succeeded()).isTrue();
        assertThat(finishing.killIssued(plain)).isFalse();
    }

    @Test
    void processDockerCliRunQuietToleratesForeignCommand() {
        // ProcessDockerCli.runQuiet 真实子进程路径：docker 不在 PATH 时按容忍语义吞掉异常
        var realCli = new ExecutorContainerService.ProcessDockerCli();
        org.assertj.core.api.Assertions.assertThatCode(
                () -> realCli.runQuiet(List.of("definitely-not-a-real-binary-xyz", "ps")))
                .doesNotThrowAnyException();
        // 有效命令：30s 窗口内正常退出，不炸
        org.assertj.core.api.Assertions.assertThatCode(
                () -> realCli.runQuiet(List.of("true")))
                .doesNotThrowAnyException();
    }

    @Test
    void orphanRecoverySkipsMalformedNamesAndIdMismatches() throws Exception {
        // line34 三分支：坏 UUID 段（task 段 / attempt 段两个变体）与 handle/task 缺失 → 全部 continue
        var handles = org.mockito.Mockito.mock(cn.rvport.backend.task.TaskRuntimeHandleRepository.class);
        var tasks = org.mockito.Mockito.mock(cn.rvport.backend.task.TaskRepository.class);
        var cli2 = org.mockito.Mockito.mock(ExecutorContainerService.DockerCli.class);
        var service = new ExecutorOrphanRecovery(handles, tasks,
                ExecutorIsolationProperties.defaults(), cli2);
        UUID task = UUID.fromString("11111111-2222-3333-4444-555555555555");
        UUID attempt = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
        when(cli2.ownedNames("bridge")).thenReturn(List.of(
                "rvport-executor-not-a-uuid-" + attempt,
                "rvport-executor-" + task + "-not-a-uuid",
                "rvport-executor-" + task + "-" + attempt));
        when(handles.findById(attempt)).thenReturn(java.util.Optional.empty());
        when(tasks.findById(task)).thenReturn(java.util.Optional.empty());

        service.recover();

        verify(cli2, never()).runQuiet(org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void orphanRecoveryRemovesVerifyTypeInactiveAttempt() throws Exception {
        // AI_MIGRATION_VERIFY 类型 + 非 ACTIVE/RUNNING 组合 → 走清理分支（verify 类型并入白名单）
        var handles = org.mockito.Mockito.mock(cn.rvport.backend.task.TaskRuntimeHandleRepository.class);
        var tasks = org.mockito.Mockito.mock(cn.rvport.backend.task.TaskRepository.class);
        var cli2 = org.mockito.Mockito.mock(ExecutorContainerService.DockerCli.class);
        var service = new ExecutorOrphanRecovery(handles, tasks,
                ExecutorIsolationProperties.defaults(), cli2);
        UUID task = UUID.fromString("22222222-2222-3333-4444-555555555555");
        UUID attempt = UUID.fromString("bbbbbbbb-bbbb-cccc-dddd-eeeeeeeeeeee");
        String name = "rvport-executor-" + task + "-" + attempt;
        when(cli2.ownedNames("bridge")).thenReturn(List.of(name));
        when(cli2.ownsContainer(name)).thenReturn(true);
        var handle = new cn.rvport.backend.task.TaskRuntimeHandleView(attempt, task,
                UUID.randomUUID(), "worker", cn.rvport.backend.task.TaskRuntimeHandleType.TASK,
                cn.rvport.backend.task.TaskRuntimeHandleStatus.WORKER_LOST,
                null, null, null, null, null, null, null, null, null, null, null);
        var execution = new cn.rvport.backend.task.TaskView(task, UUID.randomUUID(),
                cn.rvport.backend.task.RvPortTaskTypes.AI_MIGRATION_VERIFY,
                cn.rvport.backend.task.TaskStatus.FAILED, 0, null, UUID.randomUUID(),
                null, null, null, null, 60, null, null, 0);
        when(handles.findById(attempt)).thenReturn(java.util.Optional.of(handle));
        when(tasks.findById(task)).thenReturn(java.util.Optional.of(execution));

        service.recover();

        verify(cli2).runQuiet(List.of("docker", "rm", "-f", name));
    }

    @Test
    void runCommandRejectsUnsafeHostAndOutputPaths() {
        // hostWorkspace 注入护栏（逗号）与 outputHostPath 注入护栏（换行）
        assertThatThrownBy(() -> ExecutorContainerCommandFactory.runCommand("img", "c",
                Path.of("/tmp/ws"), Path.of("/tmp/bad,path"), Map.of(), Map.of(),
                ExecutorIsolationProperties.defaults(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("AI_MIGRATION_SOURCE_PATH_UNSAFE");
        assertThatThrownBy(() -> ExecutorContainerCommandFactory.runCommand("img", "c",
                Path.of("/tmp/ws"), Path.of("/tmp/ws"), Map.of(), Map.of(),
                ExecutorIsolationProperties.defaults(), Path.of("/tmp/bad\npath")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("AI_MIGRATION_SOURCE_PATH_UNSAFE");
    }

    @Test
    void runCommandOverridesOutputBindSourceForVerifyIsolation() {
        // outputHostPath 覆盖分支：output 的 bind 源指向 output/verify 宿主路径
        Path outputOverride = Path.of("/host-mirror/runs/abc/output/verify");
        List<String> command = ExecutorContainerCommandFactory.runCommand("img", "c",
                Path.of("/tmp/ws"), Path.of("/tmp/ws"), Map.of(), Map.of(),
                ExecutorIsolationProperties.defaults(), outputOverride);
        String joined = String.join(" ", command);
        assertThat(joined).contains("source=/host-mirror/runs/abc/output/verify,target=/app/output");
        assertThat(joined).contains("source=/tmp/ws/source,target=/app/source");
    }

    @Test
    void executorLogPersistsWithOutputOverrideAttemptPath() throws Exception {
        // 十参重载 + executor.log 写入 + finally 关闭 + lineSink 非 null 的 start 分支
        FinishingCli finishing = new FinishingCli();
        var service = new ExecutorContainerService(
                new ExecutorContainerProperties(null, Duration.ofMinutes(1)), finishing);
        Path logDir = Files.createTempDirectory("guard-log");
        Path logPath = logDir.resolve("output").resolve("verify").resolve("executor.log");

        var result = service.executeAttempt(TASK, workspace, workspace, Map.of(),
                ExecutorContainerService.CancellationToken.none(), null, ATTEMPT, logPath,
                line -> { }, workspace.resolve("output").resolve("verify"));

        assertThat(result.succeeded()).isTrue();
        var content = Files.readString(logPath, StandardCharsets.UTF_8);
        assertThat(content).contains("[executor] container=");
    }
}
