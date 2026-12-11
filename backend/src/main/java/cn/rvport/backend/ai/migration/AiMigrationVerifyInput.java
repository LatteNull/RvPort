package cn.rvport.backend.ai.migration;

import java.util.UUID;

/** AI_MIGRATION_VERIFY 任务的 inputSnapshot 反序列化形态。 */
@com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
public record AiMigrationVerifyInput(UUID projectId, UUID verifyRunId, UUID migrationRunId, String verifiedHead) {
}
