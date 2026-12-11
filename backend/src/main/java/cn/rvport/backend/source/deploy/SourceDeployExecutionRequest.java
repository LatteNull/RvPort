package cn.rvport.backend.source.deploy;

import java.util.UUID;

public record SourceDeployExecutionRequest(
        UUID projectId,
        UUID taskId,
        UUID sourceDeploymentId,
        UUID sourceRevisionId,
        UUID environmentId,
        Long environmentConfigVersion,
        String remotePath,
        boolean force,
        Integer timeoutSeconds,
        UUID validationBuildRunId,
        cn.rvport.backend.source.validation.ValidationSourceSnapshot validationSource
) {
    public SourceDeployExecutionRequest(UUID projectId,UUID taskId,UUID sourceDeploymentId,UUID sourceRevisionId,
            UUID environmentId,Long environmentConfigVersion,String remotePath,boolean force,Integer timeoutSeconds) {
        this(projectId,taskId,sourceDeploymentId,sourceRevisionId,environmentId,environmentConfigVersion,remotePath,force,timeoutSeconds,null,null);
    }
    public long environmentConfigVersionValue() {
        return environmentConfigVersion == null ? 0L : environmentConfigVersion;
    }
}
