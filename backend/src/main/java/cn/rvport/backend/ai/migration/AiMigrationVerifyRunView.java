package cn.rvport.backend.ai.migration;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record AiMigrationVerifyRunView(
        UUID id,
        UUID projectId,
        UUID taskId,
        UUID migrationRunId,
        String status,
        Map<String, Object> summary,
        OffsetDateTime createdAt,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt) {
}
