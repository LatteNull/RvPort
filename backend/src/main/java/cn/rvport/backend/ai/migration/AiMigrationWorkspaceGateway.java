package cn.rvport.backend.ai.migration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** 迁移运行工作区可用性判定（D6 路径 a：verify 复用迁移 run 仓库）。 */
@Component
public class AiMigrationWorkspaceGateway {
    private final cn.rvport.backend.ai.migration.executor.AiMigrationExecutorProperties executorProperties;

    public AiMigrationWorkspaceGateway(
            cn.rvport.backend.ai.migration.executor.AiMigrationExecutorProperties executorProperties) {
        this.executorProperties = executorProperties;
    }

    /** git 模式迁移 run 的持久仓库是否存在（backend 与 worker 共享 workspaceRoot 挂载）。 */
    public boolean gitRepoAvailable(UUID migrationRunId) {
        return Files.isDirectory(Path.of(executorProperties.workspaceRoot(), "runs", migrationRunId.toString(), ".git"));
    }

    public Path repoPath(UUID migrationRunId) {
        return Path.of(executorProperties.workspaceRoot(), "runs", migrationRunId.toString());
    }
}
