package cn.rvport.backend.worker;

import static org.assertj.core.api.Assertions.assertThat;

import cn.rvport.backend.task.TaskErrorCode;
import org.junit.jupiter.api.Test;

class TaskRetryPolicyTests {

    private final TaskRetryPolicy policy = new TaskRetryPolicy();
    @Test void typedReportFailureRestrictsOnlyReportAttemptsAndCumulativeBudget() {
        for(boolean allowed:new boolean[]{false,true})for(long budget:new long[]{0,10}) {
            var facts=new java.util.HashMap<String,Object>();facts.put("errorCode","REPORT_AI_EXECUTION_FAILED");facts.put("retryable",allowed);
            facts.put("remainingBudgetSeconds",budget);
            var report=new cn.rvport.backend.report.review.ReportAiExecutionFailure(facts);
            var wrapped=new cn.rvport.backend.task.TaskExecutionException(report.getMessage(),"safe",report);
            assertThat(policy.shouldRetry(report.getMessage(),wrapped)).isEqualTo(allowed && budget>0);
            assertThat(policy.shouldRetry("REPORT_AI_OUTPUT_INVALID",wrapped)).isFalse();
        }
        assertThat(policy.shouldRetry(null,new RuntimeException())).isTrue();
        assertThat(policy.shouldRetry("REPORT_AI_EXECUTION_FAILED",new cn.rvport.backend.task.TaskExecutionException("x","safe",null))).isTrue();
    }

    @Test void reportBudgetsAndImmutableInputFailuresAreTerminalWhileTransientExecutionCanRetry() {
        for(String code:java.util.List.of("REPORT_AI_REVIEW_INPUT_TOO_LARGE","REPORT_AI_BUDGET_EXHAUSTED","REPORT_AI_OUTPUT_LIMIT_EXCEEDED",
                "REPORT_AI_REVIEW_INPUT_INVALID","REPORT_AI_INDEX_INVALID",
                "REPORT_AI_INPUT_MODIFIED","REPORT_AI_CONFIGURATION_CHANGED","REPORT_AI_OUTPUT_INVALID","REPORT_AI_REVIEW_INCOMPLETE",
                "REPORT_AI_EVIDENCE_INVALID","REPORT_AI_READER_UNAVAILABLE","REPORT_AI_SANDBOX_UNAVAILABLE","REPORT_SOURCE_PATH_UNSAFE","SOURCE_CONTENT_CHANGED"))
            assertThat(policy.shouldRetry(code)).as(code).isFalse();
        for(String code:java.util.List.of("REPORT_AI_TIMEOUT","REPORT_AI_EXECUTION_FAILED"))assertThat(policy.shouldRetry(code)).isTrue();
    }

    @Test
    void analysisProtocolAndBudgetFailuresAreNotRetried() {
        assertThat(policy.shouldRetry(TaskErrorCode.ANALYSIS_NON_RETRYABLE)).isFalse();
        assertThat(policy.shouldRetry(TaskErrorCode.RESOURCE_STALE)).isFalse();
    }

    @Test
    void analysisTransientResourceFailuresRemainRetryable() {
        assertThat(policy.shouldRetry(TaskErrorCode.ANALYSIS_RETRYABLE_RESOURCE)).isTrue();
    }

    @Test
    void deterministicMigrationFailuresAreNotRetried() {
        assertThat(policy.shouldRetry(TaskErrorCode.AI_MIGRATION_NOT_RETRYABLE)).isFalse();
        assertThat(policy.shouldRetry(TaskErrorCode.AI_MIGRATION_OUTPUT_INVALID)).isFalse();
    }

    @Test
    void transientMigrationFailuresRemainRetryable() {
        // 技能克隆失败、代理超时等映射为通用处理器失败，重试可能成功。
        assertThat(policy.shouldRetry(TaskErrorCode.HANDLER_FAILED)).isTrue();
    }
}
