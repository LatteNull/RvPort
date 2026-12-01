package cn.rvport.backend.report.review;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.file.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(10)
class ReportAiResourceGuardTests {
    @TempDir Path root;
    final cn.rvport.backend.worker.TaskExecutionContext context=mock(cn.rvport.backend.worker.TaskExecutionContext.class);
    final ReportAiBudget budget=new ReportAiBudget(1,4096,4096,1,10000,1000,10);
    @Test void stopsLiveOutputGrowthAndWaitsForChildFinally() throws Exception {
        Files.createDirectory(root.resolve("output"));var stopped=new CountDownLatch(1);
        assertThatThrownBy(()->ReportAiResourceGuard.execute(root,budget,context,()->{
            try {Files.writeString(root.resolve("output/results.jsonl"),"x".repeat(1001));Thread.sleep(5000);return 1;}
            finally {stopped.countDown();}
        })).hasMessage("REPORT_AI_OUTPUT_LIMIT_EXCEEDED");
        assertThat(stopped.getCount()).isZero();
    }
    @Test void includesRuntimeCacheAndRejectsLinks() throws Exception {
        Files.createDirectory(root.resolve(".runtime"));Files.writeString(root.resolve(".runtime/cache"),"x".repeat(10001));
        assertThatThrownBy(()->ReportAiResourceGuard.check(root,budget)).hasMessage("REPORT_AI_REVIEW_INPUT_TOO_LARGE");
        Files.delete(root.resolve(".runtime/cache"));Files.createSymbolicLink(root.resolve("escape"),root.resolve(".runtime"));
        assertThatThrownBy(()->ReportAiResourceGuard.check(root,budget)).hasMessage("REPORT_AI_INPUT_MODIFIED");
    }
    @Test void preservesNormalResultsAndTypedCancellationOrExecutionErrors() throws Exception {
        assertThat(ReportAiResourceGuard.execute(root,budget,context,()->42)).isEqualTo(42);
        assertThatThrownBy(()->ReportAiResourceGuard.execute(root,budget,context,()->{throw new java.io.IOException("temporary");})).hasMessage("temporary");
        assertThatThrownBy(()->ReportAiResourceGuard.execute(root,budget,context,()->{throw new InterruptedException("cancelled");})).isInstanceOf(InterruptedException.class);
        assertThatThrownBy(()->ReportAiResourceGuard.execute(root,budget,context,()->{throw new IllegalStateException("runtime");})).hasMessage("runtime");
        assertThatThrownBy(()->ReportAiResourceGuard.execute(root,budget,context,()->{throw new Exception("private");})).hasMessage("REPORT_AI_EXECUTION_FAILED");
        doThrow(new IllegalStateException("cancelled")).when(context).throwIfCancellationRequested();
        assertThatThrownBy(()->ReportAiResourceGuard.execute(root,budget,context,()->42)).hasMessage("cancelled");
    }
}
