package cn.rvport.backend.report.review;

import static org.assertj.core.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;

class ReportAiBatchPlanTests {
    @Test void batchIdentityPreservesFrozenPolicyAndMigrationProjectionVersion() throws Exception {
        var current=manifest(List.of(item(1,"SCANNER",ReviewState.PENDING_REVIEW)));
        var prior=new ReportReviewManifest(current.projectId(),current.sourceRevisionId(),current.contextHash(),current.mode(),
                current.selection(),current.source(),current.items(),null,null,null,null,7L,"frozen-policy");
        var other=new ReportReviewManifest(current.projectId(),current.sourceRevisionId(),current.contextHash(),current.mode(),
                current.selection(),current.source(),current.items(),null,null,null,null,8L,"frozen-policy");
        var legacy=new ReportReviewManifest(current.projectId(),current.sourceRevisionId(),current.contextHash(),current.mode(),
                current.selection(),current.source(),current.items(),null,null,null,null,7L,null);
        var digest=ReportAiBatchPlan.create(prior,mapper).digest();
        assertThat(ReportAiBatchPlan.create(prior,mapper).digest()).isEqualTo(digest);
        assertThat(ReportAiBatchPlan.create(other,mapper).digest()).isNotEqualTo(digest);
        assertThat(ReportAiBatchPlan.create(legacy,mapper).digest()).isNotEqualTo(digest);
    }
    final ObjectMapper mapper=new ObjectMapper().findAndRegisterModules();
    final UUID project=UUID.randomUUID(),source=UUID.randomUUID();
    @Test void configurationDigestIsIndependentOfJvmMapIterationOrder() throws Exception {
        var first=new LinkedHashMap<String,Object>();first.put("identity","same");first.put("model",Map.of("z",1,"a",2));first.put("agentType","CODEX");
        var second=new LinkedHashMap<String,Object>();second.put("agentType","CODEX");second.put("model",new TreeMap<>(Map.of("a",2,"z",1)));second.put("identity","same");
        assertThat(ReportAiBatchPlan.hash(mapper,first)).isEqualTo(ReportAiBatchPlan.hash(mapper,second));
        second.put("identity","changed");assertThat(ReportAiBatchPlan.hash(mapper,first)).isNotEqualTo(ReportAiBatchPlan.hash(mapper,second));
        assertThat(mapper.isEnabled(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)).isFalse();
    }
    ReviewItemSnapshot item(int id,String origin,ReviewState state) {return item(id,origin,state,"sample");}
    ReviewItemSnapshot item(int id,String origin,ReviewState state,String evidence) {
        return new ReviewItemSnapshot(new UUID(0,id),origin,"KB_FINDING",source,new UUID(1,id),"identity","evidence",
                Map.of("text",evidence),"问题","Finding","key","a.c",1,1,1,2,"hash",null,null,
                new ReviewDecision(state,null,null),null,Map.of(),project);
    }
    ReportReviewManifest manifest(List<ReviewItemSnapshot> items) {
        return new ReportReviewManifest(project,source,"context",ReportMode.AI_ENHANCED,null,
                new ReportSourceSnapshotService.Manifest(source,"hash",List.of(),null),items,null,null);
    }
    ReportAiBudget limits(int perBatch,int total){return new ReportAiBudget(perBatch,65536,65536,total,1L<<30,32L<<20,7200);}
    @Test void stableOrderingBatchesAllExpectedItemsAndRetainsExcludedOutsideDenominator() throws Exception {
        var a=item(1,"SCANNER",ReviewState.TO_FIX);var b=item(2,"SCANNER",ReviewState.PENDING_REVIEW);
        var excluded=item(3,"SCANNER",ReviewState.EXCLUDED);var manual=item(4,"MANUAL",ReviewState.TO_FIX);
        var plan=ReportAiBatchPlan.create(manifest(List.of(b,manual,a,excluded)),mapper,limits(1,20));
        assertThat(plan.totalItems()).isEqualTo(2);assertThat(plan.batches()).containsExactly(List.of(a),List.of(b));
        assertThat(ReportAiBatchPlan.create(manifest(List.of(excluded,a,b,manual)),mapper,limits(1,20)).digest()).isEqualTo(plan.digest());
        assertThat(ReportAiBatchPlan.create(manifest(List.of()),mapper).batches()).isEmpty();
        assertThat(ReportAiBatchPlan.create(manifest(List.of(a,b)),mapper).batches()).hasSize(1);
        assertThat(ReportAiBatchPlan.create(manifest(List.of(a,b)),mapper,limits(2,20)).digest()).isNotEqualTo(plan.digest());
    }
    @Test void largeEvidenceDoesNotTriggerOldSingleOrTotalLimitsAndStillBindsContent() throws Exception {
        String large="证据".repeat(3_000_000); // UTF-8 超过旧 16 MiB 累计限额，同时远超旧单项限额。
        var a=item(1,"SCANNER",ReviewState.TO_FIX,large);
        var plan=ReportAiBatchPlan.create(manifest(List.of(a)),mapper);
        assertThat(plan.totalItems()).isOne();assertThat(plan.batches()).containsExactly(List.of(a));
        assertThat(ReportAiBatchPlan.create(manifest(List.of(item(1,"SCANNER",ReviewState.TO_FIX,large+"改"))),mapper).digest()).isNotEqualTo(plan.digest());
    }
    @Test void rejectsDuplicateIdsAndCountExcessWithTypedDiagnostics() {
        var a=item(1,"SCANNER",ReviewState.TO_FIX);var b=item(2,"SCANNER",ReviewState.TO_FIX);
        assertThatThrownBy(()->ReportAiBatchPlan.create(manifest(List.of(a,a)),mapper)).hasMessage("REPORT_AI_REVIEW_INPUT_INVALID");
        assertThatThrownBy(()->ReportAiBatchPlan.create(manifest(List.of(a,b)),mapper,limits(1,1)))
                .isInstanceOfSatisfying(ReportAiFailure.class,e->assertThat(e.diagnostics()).containsEntry("actual",2L).containsEntry("limit",1L).containsEntry("retryable",false));
    }
    @Test void rejectsInvalidAndAboveCeilingConfiguration() {
        long[][] invalid={{0,65536,65536,100,100000,500,10},{33,65536,65536,100,100000,500,10},
                {1,4095,65536,100,100000,500,10},{1,65537,65536,100,100000,500,10},
                {1,4096,4095,100,100000,500,10},{1,4096,65537,100,100000,500,10},
                {1,4096,4096,0,100000,500,10},{1,4096,4096,10001,100000,500,10},
                {1,4096,4096,100,100000,0,10},{1,4096,4096,100,1L<<30,(32L<<20)+1,10},
                {1,4096,4096,100,500,500,10},{1,4096,4096,100,(1L<<30)+1,500,10},
                {1,4096,4096,100,100000,500,0},{1,4096,4096,100,100000,500,7201}};
        for(long[] b:invalid)assertThatThrownBy(()->new ReportAiBudget((int)b[0],(int)b[1],(int)b[2],(int)b[3],b[4],b[5],b[6])).hasMessage("REPORT_AI_BUDGET_INVALID");
        assertThat(limits(1,1).maxActiveSeconds()).isEqualTo(7200);
    }
}
