package cn.rvport.backend.ai.migration;

import cn.rvport.backend.artifact.StoredArtifactView;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record AiMigrationVerifyResponse(
        UUID id,
        UUID projectId,
        UUID taskId,
        UUID migrationRunId,
        String status,
        Map<String, Object> summary,
        OffsetDateTime createdAt,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt,
        List<StoredArtifactView> artifacts) {

    public static AiMigrationVerifyResponse from(AiMigrationVerifyRunView run, List<StoredArtifactView> artifacts) {
        return new AiMigrationVerifyResponse(
                run.id(),
                run.projectId(),
                run.taskId(),
                run.migrationRunId(),
                run.status(),
                run.summary(),
                run.createdAt(),
                run.startedAt(),
                run.finishedAt(),
                artifacts == null ? List.of() : artifacts);
    }
}
