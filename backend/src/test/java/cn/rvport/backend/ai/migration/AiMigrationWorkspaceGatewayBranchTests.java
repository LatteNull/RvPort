package cn.rvport.backend.ai.migration;

import static org.assertj.core.api.Assertions.assertThat;

import cn.rvport.backend.ai.migration.executor.AiMigrationExecutorProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 分支覆盖补齐：Gateway 的 repo 检查降级路径（git 仓库存在/缺失两态）。 */
class AiMigrationWorkspaceGatewayBranchTests {

    @TempDir
    Path workspaceRoot;

    private AiMigrationWorkspaceGateway gateway() {
        var props = AiMigrationExecutorProperties.forMode("container",
                workspaceRoot.toString(), null);
        return new AiMigrationWorkspaceGateway(props);
    }

    @Test
    void gitRepoAvailableReturnsFalseWhenRepoDirMissing() {
        UUID missing = UUID.randomUUID();
        assertThat(gateway().gitRepoAvailable(missing)).isFalse();
    }

    @Test
    void gitRepoAvailableReturnsTrueWhenGitDirExists() throws Exception {
        UUID runId = UUID.randomUUID();
        Files.createDirectories(workspaceRoot.resolve("runs").resolve(runId.toString()).resolve(".git"));
        assertThat(gateway().gitRepoAvailable(runId)).isTrue();
    }
}
