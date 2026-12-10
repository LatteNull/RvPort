package cn.rvport.backend.kb;

import java.util.LinkedHashMap;
import java.util.Map;

public record KbFindingCounts(String policyVersion, long raw, long candidates, long excluded, long hints,
        long uncertain, long blocking) {
    public Map<String, Object> summary(Map<String, Object> original) {
        var result = new LinkedHashMap<String, Object>(original);
        var counts = new LinkedHashMap<String, Object>();
        if (original.get("summary") instanceof Map<?, ?> previous)
            previous.forEach((key, value) -> counts.put(key.toString(), value));
        counts.put("findings", raw);
        counts.put("issues", candidates);
        counts.put("hints", hints);
        counts.put("inactiveOrGuarded", excluded);
        counts.put("blocking", blocking);
        result.put("findingCount", raw);
        result.put("summary", counts);
        result.put("findingCounts", this);
        return result;
    }
}
