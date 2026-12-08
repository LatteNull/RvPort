package cn.rvport.backend.kb;

import java.util.Map;
import java.util.Set;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.impl.DSL;

/** 扫描事实的自动准入；人工复核状态不参与此规则。 */
public final class KbCandidatePolicy {
    public static final String VERSION = "kb-candidate-v1";
    private static final Set<String> SEVERITIES = Set.of("critical", "high", "medium", "low", "info");
    private KbCandidatePolicy() { }

    public enum View { CANDIDATES, ALL, EXCLUDED, HINTS }

    public static View classify(Object severity, Map<String, ?> evidence) {
        if (!valid(severity, evidence)) return View.CANDIDATES;
        if (Boolean.FALSE.equals(evidence.get("actionable")) && Boolean.FALSE.equals(evidence.get("blocking"))) {
            if ("inactive".equals(evidence.get("conclusionStatus"))) return View.EXCLUDED;
            if ("complete".equals(evidence.get("conclusionStatus")) && "info".equals(severity)) return View.HINTS;
        }
        return View.CANDIDATES;
    }

    public static boolean candidate(Map<String, Object> finding) {
        return classify(finding.get("severity"), finding.get("evidence") instanceof Map<?, ?> value
                ? stringMap(value) : Map.of()) == View.CANDIDATES;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, ?> stringMap(Map<?, ?> value) { return (Map<String, ?>) value; }

    public static boolean uncertain(Object severity, Map<String, ?> evidence) {
        return classify(severity, evidence) == View.CANDIDATES
                && (!valid(severity, evidence) || !"complete".equals(evidence.get("conclusionStatus")));
    }

    private static boolean valid(Object severity, Map<String, ?> evidence) {
        return severity instanceof String text && SEVERITIES.contains(text)
                && evidence.get("actionable") instanceof Boolean && evidence.get("blocking") instanceof Boolean
                && !(Boolean.TRUE.equals(evidence.get("blocking")) && Boolean.FALSE.equals(evidence.get("actionable")))
                && (!"inactive".equals(evidence.get("conclusionStatus")) || !Set.of("selected", "reachable", "unknown", "ambiguous", "partial")
                    .contains(String.valueOf(evidence.get("archReachability"))));
    }

    /** 每行轻量字段；不联接或提取共享报告快照。JSON 比较保留布尔类型，NULL 按未知保留。 */
    public static Field<String> category(Field<JSONB> evidence, Field<String> severity) {
        Condition valid = validCondition(evidence, severity);
        Condition nonActionable = jsonEquals(evidence, "actionable", "false").and(jsonEquals(evidence, "blocking", "false"));
        return DSL.when(valid.and(nonActionable).and(jsonEquals(evidence, "conclusionStatus", "\"inactive\"")), "EXCLUDED")
                .when(valid.and(nonActionable).and(jsonEquals(evidence, "conclusionStatus", "\"complete\""))
                        .and(severity.eq("info")), "HINTS").otherwise("CANDIDATES");
    }

    private static Condition validCondition(Field<JSONB> evidence, Field<String> severity) {
        return severity.in(SEVERITIES).and(DSL.condition("jsonb_typeof({0}->'actionable') = 'boolean'", evidence))
                .and(DSL.condition("jsonb_typeof({0}->'blocking') = 'boolean'", evidence))
                .and(jsonEquals(evidence, "blocking", "true").and(jsonEquals(evidence, "actionable", "false")).not())
                .and(DSL.condition("coalesce({0}->>'conclusionStatus', '') <> 'inactive' or "
                        + "coalesce({0}->>'archReachability', '') not in ('selected','reachable','unknown','ambiguous','partial')", evidence));
    }

    public static Condition uncertainCondition(Field<JSONB> evidence, Field<String> severity) {
        return category(evidence, severity).eq("CANDIDATES").and(DSL.condition("coalesce({0}, false) = false",
                validCondition(evidence, severity).and(jsonEquals(evidence, "conclusionStatus", "\"complete\""))));
    }

    public static Condition jsonEquals(Field<JSONB> evidence, String key, String json) {
        return DSL.condition("{0}->{1} = {2}::jsonb", evidence, DSL.val(key), DSL.val(json));
    }
}
