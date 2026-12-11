package cn.rvport.backend.testfixture;

import cn.rvport.backend.buildvalidation.BuildValidationRunView;
import cn.rvport.backend.source.validation.ValidationSourceSnapshot;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;

/** 保留运行身份，只为用例补全服务器冻结的验证元数据。 */
public final class ValidationFixtures {
    private ValidationFixtures() { }
    public static BuildValidationRunView withSnapshot(BuildValidationRunView b, ValidationSourceSnapshot snapshot) {
        var facts=new java.util.LinkedHashMap<>(b.buildFacts());
        facts.put("validationSource",new ObjectMapper().convertValue(snapshot,Map.class));
        return new BuildValidationRunView(b.id(),b.projectId(),b.taskId(),b.sourceRevisionId(),b.environmentId(),b.buildScope(),
                b.sourceDeployRunId(),b.environmentConfigVersion(),b.scriptPayloadId(),b.scriptSha256(),b.command(),b.workingDirectory(),b.timeoutSeconds(),
                b.exitCode(),b.status(),b.failureCategory(),b.mergedLogId(),b.stdoutLogId(),b.stderrLogId(),b.startedAt(),b.finishedAt(),b.createdAt(),b.environmentVariables(),facts);
    }
}
