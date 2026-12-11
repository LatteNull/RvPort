package cn.rvport.backend.buildvalidation;

import static org.assertj.core.api.Assertions.assertThat;
import cn.rvport.backend.task.TaskStatus;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BuildValidationPairTests {
    @Test void rejectsForeignSourceEnvironmentVersionAndScope() {
        Fixture f = new Fixture();
        var run = f.view();
        assertThat(BuildValidationPair.matches(run, f.project, f.source, f.environment, 7)).isTrue();
        assertThat(BuildValidationPair.matches(null, f.project, f.source, f.environment, 7)).isFalse();
        assertThat(BuildValidationPair.matches(run, f.project, null, f.environment, 7)).isFalse();
        assertThat(BuildValidationPair.matches(run, f.project, f.source, null, 7)).isFalse();
        assertThat(BuildValidationPair.matches(run, UUID.randomUUID(), f.source, f.environment, 7)).isFalse();
        assertThat(BuildValidationPair.matches(run, f.project, UUID.randomUUID(), f.environment, 7)).isFalse();
        assertThat(BuildValidationPair.matches(run, f.project, f.source, UUID.randomUUID(), 7)).isFalse();
        assertThat(BuildValidationPair.matches(run, f.project, f.source, f.environment, 8)).isFalse();
        f.scope = BuildValidationScope.SOURCE_ONLY;
        assertThat(BuildValidationPair.matches(f.view(), f.project, f.source, f.environment, 7)).isFalse();
    }

    @Test void requiresTwoSuccessfulDistinctSidesOfTheSameKnownBatchAndScript() {
        Fixture left = new Fixture(), right = new Fixture();
        right.project=left.project;right.source=left.source;
        right.facts = left.facts;
        assertThat(BuildValidationPair.succeeded(left.view(), right.view())).isTrue();
        assertThat(BuildValidationPair.succeeded(null, right.view())).isFalse();
        assertThat(BuildValidationPair.succeeded(left.view(), null)).isFalse();
        right.id = left.id;
        assertThat(BuildValidationPair.succeeded(left.view(), right.view())).isFalse();
        right.id = UUID.randomUUID(); right.environment = left.environment;
        assertThat(BuildValidationPair.succeeded(left.view(), right.view())).isFalse();
        right.environment = UUID.randomUUID(); left.status = TaskStatus.FAILED;
        assertThat(BuildValidationPair.succeeded(left.view(), right.view())).isFalse();
        left.status = TaskStatus.SUCCEEDED; right.status = TaskStatus.RUNNING;
        assertThat(BuildValidationPair.succeeded(left.view(), right.view())).isFalse();
        right.status = TaskStatus.SUCCEEDED;
        for (Map<String, Object> facts : java.util.List.<Map<String, Object>>of(Map.of(), Map.of("buildBatchId", 1),
                Map.of("buildBatchId", "unknown"), Map.of("buildBatchId", UUID.randomUUID().toString()))) {
            left.facts = facts;
            assertThat(BuildValidationPair.succeeded(left.view(), right.view())).isFalse();
        }
        left.facts = right.facts; right.sha = "other";
        assertThat(BuildValidationPair.succeeded(left.view(), right.view())).isFalse();
        left.sha = null; right.sha = null;
        assertThat(BuildValidationPair.succeeded(left.view(), right.view())).isFalse();
    }

    @Test void rejectsCrossIdentityAndIncompletePublicationMetadata() {
        for(String field:java.util.List.of("project","source","version","leftScope","rightScope","mode","identity","targetIdentity","leftDeployment","rightDeployment","batchType","batchFormat","batchMismatch")) {
            var left=new Fixture();var right=new Fixture();right.project=left.project;right.source=left.source;right.facts=left.facts;
            var facts=new java.util.HashMap<>(left.facts);
            switch(field) {
                case "project"->right.project=UUID.randomUUID();case "source"->right.source=UUID.randomUUID();case "version"->right.version=8L;
                case "leftScope"->left.scope=BuildValidationScope.SOURCE_ONLY;case "rightScope"->right.scope=BuildValidationScope.SOURCE_ONLY;
                case "mode"->facts.put("validationSource",Map.of("mode","HISTORY","sourceIdentity","fixed-published-identity"));
                case "identity"->facts.put("validationSource",Map.of("mode","CURRENT"));
                case "targetIdentity"->right.facts=Map.of("validationSource",Map.of("mode","CURRENT","sourceIdentity","other"));
                case "leftDeployment"->left.deployment=null;case "rightDeployment"->right.deployment=null;
                case "batchType"->facts.put("buildBatchId",1);case "batchFormat"->facts.put("buildBatchId","unknown");
                case "batchMismatch"->facts.put("buildBatchId",UUID.randomUUID().toString());
            }
            left.facts=facts;
            assertThat(BuildValidationPair.succeeded(left.view(),right.view())).as(field).isFalse();
        }
        var left=new Fixture();var right=new Fixture();right.project=left.project;right.source=left.source;
        left.facts=Map.of("buildBatchId",UUID.randomUUID().toString(),"validationSource",Map.of("mode","HISTORY","sourceIdentity","history"));right.facts=left.facts;
        assertThat(BuildValidationPair.succeeded(left.view(),right.view(),cn.rvport.backend.source.validation.ValidationSourceSnapshot.Mode.HISTORY)).isTrue();
    }

    private static class Fixture {
        UUID id = UUID.randomUUID(), project = UUID.randomUUID(), source = UUID.randomUUID(), environment = UUID.randomUUID(),deployment=UUID.randomUUID();
        Long version=7L;
        BuildValidationScope scope = BuildValidationScope.BOTH;
        TaskStatus status = TaskStatus.SUCCEEDED;
        String sha = "digest";
        Map<String, Object> facts = Map.of("buildBatchId", UUID.randomUUID().toString(),
                "validationSource",Map.of("mode","CURRENT","sourceIdentity","fixed-published-identity"));
        BuildValidationRunView view() {
            return new BuildValidationRunView(id, project, UUID.randomUUID(), source, environment, scope,
                    deployment, version, null, sha, "make", "/source", 60, 0, status,
                    null, null, null, null, null, null, null, Map.of(), facts);
        }
    }
}
