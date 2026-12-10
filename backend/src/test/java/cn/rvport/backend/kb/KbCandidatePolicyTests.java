package cn.rvport.backend.kb;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.jooq.impl.DSL;
import org.jooq.JSONB;
import org.jooq.SQLDialect;

class KbCandidatePolicyTests {
    @Test void scanResponsePublishesDerivedCountsWithoutChangingPersistedSummary() {
        UUID project=UUID.randomUUID(),source=UUID.randomUUID();
        var run=KbContextFixtures.scan(project,source,cn.rvport.backend.task.TaskStatus.SUCCEEDED,KbContextFixtures.CONTEXT);
        var counts=new KbFindingCounts(KbCandidatePolicy.VERSION,26,21,4,1,21,0);
        var response=KbScanResponse.from(run,KbContextFixtures.ready(project,source),false,counts);
        assertThat(response.findingCounts()).isEqualTo(counts);
        assertThat(response.summary()).containsEntry("findingCount",26L);
        assertThat(run.summary()).isEmpty();
        assertThat(KbScanResponse.from(run,KbContextFixtures.ready(project,source)).findingCounts()).isNull();
    }
    @Test void consumerFixtureSeparatesTwentySixFactsFromTwentyOneUncertainCandidates() throws Exception {
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        try(var input=getClass().getResourceAsStream("/kb-candidate-contract.json")) {
            var root=mapper.readTree(input);
            assertThat(root.path("policyVersion").asText()).isEqualTo(KbCandidatePolicy.VERSION);
            var counts=new HashMap<String,Long>();long raw=0,uncertain=0;
            for(var group:root.path("groups")) {
                Map<String,Object> evidence=mapper.convertValue(group.path("evidence"),new com.fasterxml.jackson.core.type.TypeReference<>(){});
                var view=KbCandidatePolicy.classify(group.path("severity").asText(),evidence);
                assertThat(view.name()).isEqualTo(group.path("view").asText());
                int repeat=group.path("repeat").asInt();raw+=repeat;counts.merge(view.name().toLowerCase(java.util.Locale.ROOT),(long)repeat,Long::sum);
                if(KbCandidatePolicy.uncertain(group.path("severity").asText(),evidence)) uncertain+=repeat;
            }
            counts.put("raw",raw);counts.put("uncertain",uncertain);counts.put("blocking",0L);
            root.path("expected").properties().forEach(entry->assertThat(counts.get(entry.getKey())).isEqualTo(entry.getValue().asLong()));
        }
    }
    static Map<String,Object> evidence(String status, Object actionable, Object blocking) {
        var result = new LinkedHashMap<String,Object>();
        result.put("conclusionStatus", status); result.put("actionable", actionable); result.put("blocking", blocking);
        return result;
    }

    @Test void onlyConsistentExcludedAndCompleteHintsLeaveCandidates() {
        assertThat(KbCandidatePolicy.classify("high", evidence("inactive",false,false))).isEqualTo(KbCandidatePolicy.View.EXCLUDED);
        assertThat(KbCandidatePolicy.classify("info", evidence("complete",false,false))).isEqualTo(KbCandidatePolicy.View.HINTS);
        var comment=evidence("complete",false,false); comment.put("archReachability","unknown");
        assertThat(KbCandidatePolicy.classify("info",comment)).isEqualTo(KbCandidatePolicy.View.HINTS);
        for (String status : List.of("partial","unknown","ambiguous","unexpected","complete")) {
            var evidence = evidence(status,false,false);
            assertThat(KbCandidatePolicy.classify("low",evidence)).isEqualTo(KbCandidatePolicy.View.CANDIDATES);
            assertThat(KbCandidatePolicy.uncertain("low",evidence)).isEqualTo(!status.equals("complete"));
        }
        assertThat(KbCandidatePolicy.uncertain("high",evidence("inactive",false,false))).isFalse();
        assertThat(KbCandidatePolicy.candidate(Map.of("severity","high","evidence",evidence("inactive",false,false)))).isFalse();
        assertThat(KbCandidatePolicy.candidate(Map.of())).isTrue();
        assertThat(KbCandidatePolicy.candidate(Map.of("evidence","malformed"))).isTrue();
    }

    @Test void malformedTypesMissingFieldsAndContradictionsAreNeverSilentlyDropped() {
        for (Object severity : Arrays.asList(null, 1, "invalid"))
            assertThat(KbCandidatePolicy.classify(severity,evidence("inactive",false,false))).isEqualTo(KbCandidatePolicy.View.CANDIDATES);
        for (Object value : Arrays.asList(null,"false",0,List.of())) {
            assertThat(KbCandidatePolicy.classify("high",evidence("inactive",value,false))).isEqualTo(KbCandidatePolicy.View.CANDIDATES);
            assertThat(KbCandidatePolicy.classify("info",evidence("complete",false,value))).isEqualTo(KbCandidatePolicy.View.CANDIDATES);
        }
        assertThat(KbCandidatePolicy.classify("high",evidence("inactive",true,false))).isEqualTo(KbCandidatePolicy.View.CANDIDATES);
        assertThat(KbCandidatePolicy.uncertain("info",evidence("complete",false,true))).isTrue();
        assertThat(KbCandidatePolicy.classify("high",evidence("complete",true,true))).isEqualTo(KbCandidatePolicy.View.CANDIDATES);
        assertThat(KbCandidatePolicy.uncertain("high",evidence("complete",true,true))).isFalse();
        assertThat(KbCandidatePolicy.classify("high",evidence(null,false,false))).isEqualTo(KbCandidatePolicy.View.CANDIDATES);
        for (String reach : List.of("selected","reachable","unknown","ambiguous","partial")) {
            var proof = evidence("inactive",false,false); proof.put("archReachability",reach);
            assertThat(KbCandidatePolicy.classify("high",proof)).isEqualTo(KbCandidatePolicy.View.CANDIDATES);
        }
        var active=evidence("complete",true,true); active.put("archReachability","selected");
        assertThat(KbCandidatePolicy.uncertain("high",active)).isFalse();
    }

    @Test void countsPreserveOriginalSummaryAndAuditDenominator() {
        var counts=new KbFindingCounts(KbCandidatePolicy.VERSION,26,21,4,1,21,0);
        var original=Map.<String,Object>of("summary",Map.of("issues",25,"diagnostics",3));
        var summary=counts.summary(original);
        assertThat(summary).containsEntry("findingCount",26L).containsEntry("findingCounts",counts);
        assertThat((Map<?,?>)summary.get("summary")).isEqualTo(Map.of("findings",26L,"issues",21L,"hints",1L,"inactiveOrGuarded",4L,"blocking",0L,"diagnostics",3));
        assertThat(original).containsEntry("summary",Map.of("issues",25,"diagnostics",3));
        assertThat(counts.summary(Map.of())).containsKey("summary");
    }

    @Test void requestDefaultsAndSqlRetainTypedJsonAndUnknownSemantics() {
        var request = new FindingListRequest(null,null,null,null,null,null,null,null,null,null,null);
        assertThat(request.normalizedView()).isEqualTo(KbCandidatePolicy.View.CANDIDATES);
        for (var view : KbCandidatePolicy.View.values()) assertThat(new FindingListRequest(1,10,null,null,null,null,null,null,null,null,null,view.name()).normalizedView()).isEqualTo(view);
        assertThatThrownBy(()->new FindingListRequest(1,10,null,null,null,null,null,null,null,null,null,"invalid").normalizedView()).isInstanceOf(IllegalArgumentException.class);
        var sql=DSL.using(SQLDialect.POSTGRES).renderInlined(KbCandidatePolicy.uncertainCondition(
                DSL.field("evidence",JSONB.class),DSL.field("severity",String.class)));
        assertThat(sql).contains("jsonb_typeof", "coalesce", "::jsonb", "CANDIDATES").doesNotContain("report_review_runs");
    }
}
