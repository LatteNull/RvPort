package cn.rvport.backend.source.validation;

import cn.rvport.backend.workflow.ProjectContextSnapshot;
import java.util.List;
import java.util.UUID;

/** 固定发布身份；基线确认代、工作区事件版本不参与身份计算。 */
public record ValidationSourceSnapshot(UUID projectId, UUID sourceRevisionId, String commit, String treeHash,
        String origin, UUID publicationOperationId, UUID migrationRunId, Long resultVersion, String sourceIdentity,
        Mode mode, long runtimeEnvironmentVersion, List<Environment> environments) {
    public enum Mode { CURRENT, HISTORY }
    public record Environment(UUID id, String role, long configVersion) { }
    public ValidationSourceSnapshot {
        environments = environments == null ? List.of() : List.copyOf(environments);
    }
    public ProjectContextSnapshot context() {
        return new ProjectContextSnapshot(sourceRevisionId, runtimeEnvironmentVersion);
    }
}
