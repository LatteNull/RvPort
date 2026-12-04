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
    @Test void acceptsOnlySamePackageLinksInDshCacheWithoutFollowingOrChargingInstalledTree() throws Exception {
        Path workspace=Files.createDirectory(root.resolve("workspace")),installed=Files.createDirectory(root.resolve("installed"));
        Path cache=Files.createDirectories(workspace.resolve(".runtime/.dsh/profiles/node_modules"));
        Path pkg=Files.createDirectory(installed.resolve("yaml"));Files.writeString(pkg.resolve("large"),"x".repeat(20000));
        Path link=Files.createSymbolicLink(cache.resolve("yaml"),pkg);
        ReportAiResourceGuard.check(workspace,budget,installed);
        Path optional=Files.createSymbolicLink(cache.resolve("optional"),installed.resolve("optional"));
        Path nested=Files.createDirectories(installed.resolve("parent/node_modules/nested"));
        Files.createSymbolicLink(cache.resolve("nested"),nested);
        ReportAiResourceGuard.check(workspace,budget,installed);
        Files.delete(optional);
        assertThat(ReportAiResourceGuard.trustedDependencyLink(workspace,cache,installed)).isFalse();
        assertThat(ReportAiResourceGuard.trustedDependencyLink(workspace,pkg,installed)).isFalse();
        Files.delete(link);Files.createSymbolicLink(link,root.resolve("missing"));
        assertThatThrownBy(()->ReportAiResourceGuard.check(workspace,budget,installed)).hasMessage("REPORT_AI_INPUT_MODIFIED");
        Files.delete(link);Files.createSymbolicLink(link,root);
        assertThatThrownBy(()->ReportAiResourceGuard.check(workspace,budget,installed)).hasMessage("REPORT_AI_INPUT_MODIFIED");
        Files.delete(link);Path other=Files.createDirectory(installed.resolve("other"));Files.createSymbolicLink(link,other);
        assertThatThrownBy(()->ReportAiResourceGuard.check(workspace,budget,installed)).hasMessage("REPORT_AI_INPUT_MODIFIED");
        Files.delete(link);Files.createSymbolicLink(workspace.resolve("output"),pkg);
        assertThatThrownBy(()->ReportAiResourceGuard.check(workspace,budget,installed)).hasMessage("REPORT_AI_INPUT_MODIFIED");
    }
}
