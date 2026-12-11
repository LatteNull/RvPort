package cn.rvport.backend.source.validation;

import cn.rvport.backend.buildvalidation.BuildValidationRunView;
import cn.rvport.backend.buildvalidation.BuildValidationScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public final class ValidationRunIdentity {
    private ValidationRunIdentity() { }
    public static ValidationSourceSnapshot require(BuildValidationRunView run,ObjectMapper mapper) {
        try {
            if(run.buildFacts()==null) throw ValidationSourceErrors.unavailable();
            var snapshot=mapper.convertValue(run.buildFacts().get("validationSource"),ValidationSourceSnapshot.class);
            if(snapshot==null || run.buildScope()!=BuildValidationScope.BOTH
                    || snapshot.mode()==null || snapshot.sourceIdentity()==null || snapshot.sourceIdentity().length()!=64
                    || !Objects.equals(snapshot.projectId(),run.projectId())
                    || !Objects.equals(snapshot.sourceRevisionId(),run.sourceRevisionId())
                    || !Objects.equals(snapshot.runtimeEnvironmentVersion(),run.environmentConfigVersion()))
                throw ValidationSourceErrors.unavailable();
            UUID.fromString(Objects.toString(run.buildFacts().get("buildBatchId"),""));
            return snapshot;
        } catch(IllegalArgumentException e) { throw ValidationSourceErrors.unavailable(); }
    }
    public static boolean current(BuildValidationRunView run,ValidationSourceSnapshot target) {
        return run!=null && currentFacts(run.buildFacts(),target) && target.projectId().equals(run.projectId()) && target.sourceRevisionId().equals(run.sourceRevisionId()) && Objects.equals(target.runtimeEnvironmentVersion(),run.environmentConfigVersion());
    }
    public static boolean currentFacts(Map<String,Object> facts,ValidationSourceSnapshot target) {
        if(facts==null || target==null || !(facts.get("validationSource") instanceof Map<?,?> source)) return false;
        try {
            var snapshot=new ObjectMapper().convertValue(source,ValidationSourceSnapshot.class);
            return snapshot.mode()==ValidationSourceSnapshot.Mode.CURRENT && snapshot.equals(target);
        } catch(IllegalArgumentException e) { return false; }
    }
}
