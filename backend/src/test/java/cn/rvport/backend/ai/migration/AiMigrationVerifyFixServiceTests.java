package cn.rvport.backend.ai.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.rvport.backend.ai.migration.AiMigrationVerifyFixService.FixDiffView;
import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.project.ProjectAccessService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * 修复提交提取（修订 1 切片 2）：gateway.reflowFixPatch 对真 git 仓库提取 verifiedHead..HEAD
 * 区间的修复改动；fixDiff 归属校验（404 形态与 getVerification 一致）。
 *
 * <p>git 提交身份用 {@code -c user.name/-c user.email} 临时注入（测试无需读写全局配置）。
 */
@ExtendWith(MockitoExtension.class)
class AiMigrationVerifyFixServiceTests {

    @Mock AiMigrationVerifyRepository verifyRepository;
    @Mock ProjectAccessService projectAccessService;

    @TempDir
    Path tempDir;

    AiMigrationWorkspaceGateway gateway;
    AiMigrationVerifyFixService service;
    UUID projectId = UUID.randomUUID();
    UUID verifyRunId = UUID.randomUUID();
    UUID migrationRunId = UUID.randomUUID();
    UUID actorId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        gateway = newGateway();
        service = new AiMigrationVerifyFixService(gateway, verifyRepository, projectAccessService);
    }

    private AiMigrationWorkspaceGateway newGateway() {
        var props = cn.rvport.backend.ai.migration.executor.AiMigrationExecutorProperties.forMode(
                "container", tempDir.toString(), null);
        return new AiMigrationWorkspaceGateway(props,
                new MigrationRepoService(new MigrationRepoService.ProcessGitCli()),
                new com.fasterxml.jackson.databind.ObjectMapper());
    }

    /** 真 git 提交链：init → 初始提交（记录 HEAD 为 verifiedHead）→ 修复提交。返回 verifiedHead。 */
    private String commitRealRepo(UUID runId) throws IOException, InterruptedException {
        Path repo = tempDir.resolve("runs").resolve(runId.toString());
        Files.createDirectories(repo);
        git(repo, "init", "-q");
        Files.writeString(repo.resolve("source.c"), "int main(){return 0;}\n");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "--allow-empty", "-m",
                "Save type:manual stage:init src:rvport-init reason:first-init");
        String verifiedHead = git(repo, "rev-parse", "HEAD").trim();
        // pi 在容器内的修复提交：改动文件后二次提交
        Files.writeString(repo.resolve("source.c"), "int main(){return 1;}\n");
        Files.writeString(repo.resolve("fix.txt"), "reflow fix\n");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "fix: reflow compile errors");
        return verifiedHead;
    }

    private AiMigrationVerifyRunView run(Map<String, Object> summary) {
        return new AiMigrationVerifyRunView(verifyRunId, projectId, UUID.randomUUID(), migrationRunId,
                "FAILED", summary, OffsetDateTime.now(), OffsetDateTime.now(), OffsetDateTime.now());
    }

    /** 真 git 命令（临时提交身份）；返回 stdout，非零退出抛错。 */
    private String git(Path repo, String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of("git", "--no-pager",
                "-c", "user.name=t", "-c", "user.email=t@t"));
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repo.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output;
        try (var in = process.getInputStream()) {
            output = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        if (process.waitFor() != 0) {
            throw new IllegalStateException("git " + String.join(" ", args) + " failed: " + output);
        }
        return output;
    }

    @Test
    void reflowFixPatchExtractsCommittedFixesAfterVerifiedHead() throws Exception {
        String verifiedHead = commitRealRepo(migrationRunId);
        AiMigrationVerifyRunView run = run(Map.of("verifiedHead", verifiedHead,
                "failureReason", "FAIL: 3 cases failed"));

        FixDiffView view = gateway.reflowFixPatch(run);

        assertThat(view.hasFixes()).isTrue();
        assertThat(view.baseRef()).isEqualTo(verifiedHead);
        assertThat(view.headRef()).isNotEqualTo(verifiedHead).hasSize(40);
        assertThat(view.files()).containsExactlyInAnyOrder("source.c", "fix.txt");
        assertThat(view.patch()).contains("diff --git").contains("fix.txt").contains("return 1;");
        assertThat(view.reason()).isEqualTo("FAIL: 3 cases failed");
    }

    @Test
    void reflowFixPatchReportsNoFixesWhenHeadEqualsVerifiedHead() throws Exception {
        String verifiedHead = commitRealRepo(migrationRunId);
        // HEAD 回到 verifiedHead（agent 改动被还原/无新提交）
        git(tempDir.resolve("runs").resolve(migrationRunId.toString()), "reset", "-q", "--hard", verifiedHead);

        FixDiffView view = gateway.reflowFixPatch(run(Map.of("verifiedHead", verifiedHead)));

        assertThat(view.hasFixes()).isFalse();
        assertThat(view.baseRef()).isNull();
        assertThat(view.headRef()).isNull();
        assertThat(view.files()).isNull();
        assertThat(view.patch()).isNull();
        assertThat(view.reason()).isNull();
    }

    @Test
    void reflowFixPatchReportsNoFixesWithoutVerifiedHeadInSummary() throws Exception {
        // 旧输入/旧 run：summary 无 verifiedHead 键或值为空——无基线可比，直接判无修复
        assertThat(gateway.reflowFixPatch(run(Map.of())).hasFixes()).isFalse();
        // singletonMap 允许 null 值（Map.of 不允许）——JSON 往返后 null 键的形态
        assertThat(gateway.reflowFixPatch(run(java.util.Collections.singletonMap("verifiedHead", null)))
                .hasFixes()).isFalse();
        assertThat(gateway.reflowFixPatch(run(Map.of("verifiedHead", ""))).hasFixes()).isFalse();
        assertThat(gateway.reflowFixPatch(run(Map.of("verifiedHead", "null"))).hasFixes()).isFalse();
        // 无修复形态的后四项全 null
        FixDiffView view = gateway.reflowFixPatch(run(Map.of()));
        assertThat(view.baseRef()).isNull();
        assertThat(view.files()).isNull();
    }

    @Test
    void fixDiffLoadsRunChecksProjectAccessThenDelegatesToGateway() throws Exception {
        String verifiedHead = commitRealRepo(migrationRunId);
        AiMigrationVerifyRunView run = run(Map.of("verifiedHead", verifiedHead,
                "failureReason", "FAIL: x"));
        when(verifyRepository.findRun(verifyRunId)).thenReturn(Optional.of(run));

        FixDiffView view = service.fixDiff(verifyRunId, actorId, false);

        assertThat(view.hasFixes()).isTrue();
        verify(projectAccessService).requireProjectAccess(projectId, actorId, false);
        verify(verifyRepository).findRun(verifyRunId);
    }

    @Test
    void fixDiffRejectsUnknownVerifyRunBeforeAccessCheck() {
        when(verifyRepository.findRun(verifyRunId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.fixDiff(verifyRunId, actorId, false))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("AI_MIGRATION_VERIFY_RUN_NOT_FOUND");
        verify(projectAccessService, never()).requireProjectAccess(any(), any(), anyBoolean());
    }

    @Test
    void fixDiffRejectsCrossProjectActorWithNotFound() {
        // 归属校验形态与 getVerification 一致：ProjectAccessService 抛 404（PROJECT_NOT_FOUND）
        when(verifyRepository.findRun(verifyRunId)).thenReturn(Optional.of(run(Map.of())));
        when(projectAccessService.requireProjectAccess(projectId, actorId, false))
                .thenThrow(new ApiException(org.springframework.http.HttpStatus.NOT_FOUND,
                        "PROJECT_NOT_FOUND", "项目不存在"));

        assertThatThrownBy(() -> service.fixDiff(verifyRunId, actorId, false))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("PROJECT_NOT_FOUND");
        verify(verifyRepository).findRun(verifyRunId);
    }
}
