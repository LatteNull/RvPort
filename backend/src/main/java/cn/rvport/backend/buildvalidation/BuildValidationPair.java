package cn.rvport.backend.buildvalidation;

import cn.rvport.backend.task.TaskStatus;
import java.util.Objects;
import java.util.UUID;

/** 当前双端验证必须来自同一次请求；任何未知历史批次均不猜测为有效。 */
public final class BuildValidationPair {
    private BuildValidationPair() { }

    public static boolean matches(BuildValidationRunView run, UUID project, UUID source, UUID environment, long version) {
        return run != null && source != null && environment != null
                && project.equals(run.projectId()) && source.equals(run.sourceRevisionId())
                && environment.equals(run.environmentId()) && Objects.equals(version, run.environmentConfigVersion())
                && run.buildScope() == BuildValidationScope.BOTH;
    }

    public static boolean succeeded(BuildValidationRunView source, BuildValidationRunView target) {
        return succeeded(source,target,cn.rvport.backend.source.validation.ValidationSourceSnapshot.Mode.CURRENT);
    }

    public static boolean succeeded(BuildValidationRunView source, BuildValidationRunView target,
            cn.rvport.backend.source.validation.ValidationSourceSnapshot.Mode mode) {
        if (source == null || target == null || source.id().equals(target.id())
                || Objects.equals(source.environmentId(), target.environmentId())
                || !Objects.equals(source.projectId(),target.projectId()) || !Objects.equals(source.sourceRevisionId(),target.sourceRevisionId())
                || !Objects.equals(source.environmentConfigVersion(),target.environmentConfigVersion())
                || source.buildScope()!=BuildValidationScope.BOTH || target.buildScope()!=BuildValidationScope.BOTH
                || source.status() != TaskStatus.SUCCEEDED || target.status() != TaskStatus.SUCCEEDED) return false;
        Object batch = source.buildFacts().get("buildBatchId");
        Object identity=source.buildFacts().get("validationSource");
        if(!(identity instanceof java.util.Map<?,?> snapshot) || !mode.name().equals(snapshot.get("mode"))
                || snapshot.get("sourceIdentity")==null || !identity.equals(target.buildFacts().get("validationSource"))
                || source.sourceDeployRunId()==null || target.sourceDeployRunId()==null) return false;
        return batch instanceof String id && id.matches("[0-9a-fA-F-]{36}")
                && batch.equals(target.buildFacts().get("buildBatchId"))
                && Objects.equals(source.scriptSha256(), target.scriptSha256()) && source.scriptSha256() != null;
    }
}
