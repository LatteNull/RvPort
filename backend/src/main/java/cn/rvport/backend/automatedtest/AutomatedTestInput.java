package cn.rvport.backend.automatedtest;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record AutomatedTestInput(
        UUID projectId,
        UUID testRunId,
        UUID buildRunId,
        UUID sourceRevisionId,
        UUID environmentId,
        Long environmentConfigVersion,
        UUID testBatchId,
        TestBatchRole testBatchRole,
        String command,
        String workingDirectory,
        Integer timeoutSeconds,
        Map<String, String> environmentVariables,
        List<AutomatedTestReportTarget> reportTargets,
        UUID configurationUserId,
        String buildRoot,
        cn.rvport.backend.source.validation.ValidationSourceSnapshot validationSource,
        UUID buildBatchId,
        UUID sourceDeploymentId
) {
    public AutomatedTestInput(UUID projectId,UUID testRunId,UUID buildRunId,UUID sourceRevisionId,UUID environmentId,
            Long environmentConfigVersion,UUID testBatchId,TestBatchRole testBatchRole,String command,String workingDirectory,
            Integer timeoutSeconds,Map<String,String> environmentVariables,List<AutomatedTestReportTarget> reportTargets,UUID configurationUserId) {
        this(projectId,testRunId,buildRunId,sourceRevisionId,environmentId,environmentConfigVersion,testBatchId,testBatchRole,
                command,workingDirectory,timeoutSeconds,environmentVariables,reportTargets,configurationUserId,null,null,null,null);
    }
}
