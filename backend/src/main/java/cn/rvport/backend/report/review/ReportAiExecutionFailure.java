package cn.rvport.backend.report.review;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 只持有安全事实；原始进程输出和第三方异常不得进入异常链或持久化。 */
public final class ReportAiExecutionFailure extends IOException {
    private final Map<String,Object> details = new LinkedHashMap<>();
    public ReportAiExecutionFailure(Map<String,Object> safeFacts) {
        super((String)safeFacts.get("errorCode"));
        details.put("schemaVersion", "report-ai-execution-diagnostic.v1");
        details.put("diagnosticId", UUID.randomUUID().toString());
        for(String field:List.of("taskId","reportId","attemptId","batchIndex","batchNumber","totalBatches",
                "totalItems","validatedItems","validatedBatches","planDigest","configurationDigest"))details.put(field,null);
        details.putAll(safeFacts);
    }
    ReportAiExecutionFailure context(Map<String,Object> identity) { details.putAll(identity); return this; }
    public Map<String,Object> diagnostics() { return Collections.unmodifiableMap(new LinkedHashMap<>(details)); }
    public boolean retryable() { return Boolean.TRUE.equals(details.get("retryable")); }
    public void secondary(String category) {
        if (!java.util.Set.of("BUDGET_SETTLEMENT", "LOG_PERSISTENCE", "REPORT_PERSISTENCE", "CLEANUP").contains(category))
            throw new IllegalArgumentException("Unknown secondary category");
        @SuppressWarnings("unchecked") var prior = (List<String>)details.getOrDefault("secondaryFailures", List.of());
        if (prior.size() < 4) {
            var next = new ArrayList<>(prior); next.add(category); details.put("secondaryFailures", List.copyOf(next));
        } else details.put("secondaryFailureOverflow", ((Number)details.getOrDefault("secondaryFailureOverflow", 0)).intValue() + 1);
    }
    void remainingBudget(long seconds) { details.put("remainingBudgetSeconds", Math.max(0,seconds)); }
    public boolean budgetAvailable() { return ((Number)details.getOrDefault("remainingBudgetSeconds", 1)).longValue() > 0; }
}
