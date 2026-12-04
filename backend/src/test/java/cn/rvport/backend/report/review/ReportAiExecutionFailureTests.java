package cn.rvport.backend.report.review;

import static org.assertj.core.api.Assertions.*;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReportAiExecutionFailureTests {
    @Test void diagnosticsSnapshotsAreImmutableAndSecondaryFailuresBounded() {
        var failure=new ReportAiExecutionFailure(Map.of("errorCode","REPORT_AI_EXECUTION_FAILED","retryable",true));
        assertThat(failure.getCause()).isNull();assertThat(failure.budgetAvailable()).isTrue();
        var before=failure.diagnostics();
        for(int i=0;i<6;i++)failure.secondary("CLEANUP");
        assertThat(before).doesNotContainKey("secondaryFailures");
        assertThat(failure.diagnostics()).containsEntry("secondaryFailureOverflow",2);
        assertThat((java.util.List<?>)failure.diagnostics().get("secondaryFailures")).hasSize(4);
        assertThatThrownBy(()->failure.secondary("PRIVATE")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->failure.diagnostics().put("bad","secret")).isInstanceOf(UnsupportedOperationException.class);
        failure.remainingBudget(-2);assertThat(failure.budgetAvailable()).isFalse();
        failure.remainingBudget(20);assertThat(failure.budgetAvailable()).isTrue();assertThat(failure.retryable()).isTrue();
    }
}
