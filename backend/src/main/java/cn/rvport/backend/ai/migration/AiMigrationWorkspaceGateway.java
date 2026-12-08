package cn.rvport.backend.ai.migration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** 迁移运行工作区可用性判定（D6 路径 a：verify 复用迁移 run 仓库）。 */
@Component
public class AiMigrationWorkspaceGateway {
    private final cn.rvport.backend.ai.migration.executor.AiMigrationExecutorProperties executorProperties;
    /** 组合注入（非接口）：迁移仓库 git 能力（aiCommitHash/headHashOrThrow）。 */
    private final MigrationRepoService migrationRepoService;
    private final ObjectMapper mapper;

    public AiMigrationWorkspaceGateway(
            cn.rvport.backend.ai.migration.executor.AiMigrationExecutorProperties executorProperties) {
        this(executorProperties, new MigrationRepoService(), new ObjectMapper());
    }

    @Autowired
    public AiMigrationWorkspaceGateway(
            cn.rvport.backend.ai.migration.executor.AiMigrationExecutorProperties executorProperties,
            MigrationRepoService migrationRepoService, ObjectMapper mapper) {
        this.executorProperties = executorProperties;
        this.migrationRepoService = migrationRepoService;
        this.mapper = mapper;
    }

    /** git 模式迁移 run 的持久仓库是否存在（backend 与 worker 共享 workspaceRoot 挂载）。 */
    public boolean gitRepoAvailable(UUID migrationRunId) {
        return Files.isDirectory(Path.of(executorProperties.workspaceRoot(), "runs", migrationRunId.toString(), ".git"));
    }

    public Path repoPath(UUID migrationRunId) {
        return Path.of(executorProperties.workspaceRoot(), "runs", migrationRunId.toString());
    }

    /** 迁移产物提交（ai-finish）是否存在于 run 仓库历史；git 失败（unborn 分支/非 git 布局/损坏）返回 false。 */
    public boolean migrationArtifactCommitExists(UUID migrationRunId) {
        try {
            String hash = migrationRepoService.aiCommitHash(repoPath(migrationRunId));
            return hash != null && !hash.isBlank();
        } catch (IOException | RuntimeException failure) {
            // ProcessGitCli 对非零退出（无提交的空仓库 git log 退出 128）抛 IllegalStateException——
            // 与 IOException 同视：读不出历史即无产物提交。
            return false;
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** migration_result.json 的条目状态清单；文件缺失/解析失败返回 null（旧 run 兼容，调用侧放行）。 */
    public List<String> readMigrationEntryStatuses(UUID migrationRunId) {
        Path resultFile = repoPath(migrationRunId).resolve("output").resolve("migration_result.json");
        if (!Files.isRegularFile(resultFile)) {
            return null;
        }
        try {
            JsonNode entries = mapper.readTree(resultFile.toFile()).path("entries");
            if (!entries.isArray() || entries.isEmpty()) {
                return null;
            }
            List<String> statuses = new ArrayList<>();
            for (JsonNode entry : entries) {
                statuses.add(entry.path("status").asText(null));
            }
            return statuses;
        } catch (IOException | RuntimeException failure) {
            return null;
        }
    }

    /** run 仓库 HEAD 指纹；git 失败（unborn 分支/损坏）返回 null，不阻塞发起链。 */
    public String headHash(UUID migrationRunId) {
        try {
            return migrationRepoService.headHashOrThrow(repoPath(migrationRunId));
        } catch (IOException | RuntimeException failure) {
            return null;
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            return null;
        }
    }
}
