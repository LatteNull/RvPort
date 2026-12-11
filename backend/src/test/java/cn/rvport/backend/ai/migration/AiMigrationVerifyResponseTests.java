package cn.rvport.backend.ai.migration;

import static org.assertj.core.api.Assertions.assertThat;

import cn.rvport.backend.artifact.StoredArtifactView;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AiMigrationVerifyResponse.from：artifacts null 兜底 List.of()（防 NTP 空指针序列化）。 */
class AiMigrationVerifyResponseTests {

    @Test
    void fromMapsNullArtifactsToEmptyListAndPassesThroughFields() {
        var runId = UUID.randomUUID();
        var projectId = UUID.randomUUID();
        var taskId = UUID.randomUUID();
        var migrationRunId = UUID.randomUUID();
        var now = OffsetDateTime.now();
        var run = new AiMigrationVerifyRunView(runId, projectId, taskId, migrationRunId, "SUCCEEDED",
                Map.of("verifyStatus", "PASS"), now, now, now);

        var withNull = AiMigrationVerifyResponse.from(run, null);
        assertThat(withNull.id()).isEqualTo(runId);
        assertThat(withNull.projectId()).isEqualTo(projectId);
        assertThat(withNull.taskId()).isEqualTo(taskId);
        assertThat(withNull.migrationRunId()).isEqualTo(migrationRunId);
        assertThat(withNull.status()).isEqualTo("SUCCEEDED");
        assertThat(withNull.summary()).containsEntry("verifyStatus", "PASS");
        assertThat(withNull.createdAt()).isEqualTo(now);
        assertThat(withNull.startedAt()).isEqualTo(now);
        assertThat(withNull.finishedAt()).isEqualTo(now);
        assertThat(withNull.artifacts()).isEmpty();

        var artifact = new StoredArtifactView(UUID.randomUUID(), projectId, taskId,
                cn.rvport.backend.artifact.StoredArtifactOwnerType.AI_MIGRATION, runId, "VERIFY_RESULT_V1",
                "bucket", "object", "application/json", 10, "sha", Map.of(), null);
        var withList = AiMigrationVerifyResponse.from(run, List.of(artifact));
        assertThat(withList.artifacts()).containsExactly(artifact);
    }
}
