package cn.rvport.backend.codexprovider;

import static org.assertj.core.api.Assertions.assertThat;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class BoundedProcessOutputTests {
    @Test void independentStreamsKeepHeadAndRecentTail() {
        var output = new BoundedProcessOutput();
        output.append("STDOUT", "HEAD" + "x".repeat(100000) + "TAIL中🚀");
        output.append("STDERR", "late error");
        output.complete("STDOUT"); output.complete("STDERR");
        assertThat(output.text("STDOUT")).startsWith("HEAD").endsWith("TAIL中🚀");
        assertThat(output.text("STDERR")).isEqualTo("late error");
        assertThat(output.mergedOutput()).endsWith("[STDERR] late error");
        var capture = output.capture("STDOUT");
        assertThat(capture.observedBytes()).isEqualTo(100015);
        assertThat(capture.retainedBytes()).isLessThanOrEqualTo(65536);
        assertThat(capture.droppedBytes()).isEqualTo(capture.observedBytes() - capture.retainedBytes());
        assertThat(capture.truncated()).isTrue(); assertThat(capture.captureComplete()).isTrue();
    }
    @Test void shortOutputsKeepObservedOrderAndNoDuplicateOverlap() {
        var output = new BoundedProcessOutput();
        output.append("STDOUT", ""); output.append("STDOUT", "ab"); output.append("STDOUT", "中");
        output.append("STDERR", "🚀"); output.append("STDOUT", "cd");
        assertThat(output.mergedOutput()).isEqualTo("[STDOUT] ab中[STDERR] 🚀[STDOUT] cd");
        assertThat(output.capture("STDOUT")).isEqualTo(new OutputCapture(7,7,0,false,false));
        output.append("STDOUT", "x".repeat(30000));
        assertThat(output.text("STDOUT")).isEqualTo("ab中cd" + "x".repeat(30000));
    }
    @Test void unicodeAndTinyAlternatingWritesRemainBounded() {
        var output = new BoundedProcessOutput();
        for(int i=0;i<10000;i++) { output.append("STDOUT", "中"); output.append("STDERR", "🚀"); }
        assertThat(output.fragments()).isLessThanOrEqualTo(4096);
        assertThat(output.capture("STDOUT").observedBytes()).isEqualTo(30000);
        assertThat(output.capture("STDERR").observedBytes()).isEqualTo(40000);
        assertThat(output.capture("STDOUT").truncated()).isTrue();
        assertThat(output.mergedOutput().getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(131072);
        assertThat(output.mergedOutput()).doesNotContain("�", "?");
    }
    @Test void unicodeHeadAndTailCutsNeverSplitCharacters() {
        var output = new BoundedProcessOutput();
        output.append("STDOUT", "a".repeat(16383) + "中" + "🚀".repeat(20000));
        output.append("STDOUT", "结尾");
        assertThat(output.text("STDOUT")).startsWith("a".repeat(16383)).endsWith("结尾").doesNotContain("�");
        assertThat(output.capture("STDOUT").retainedBytes()).isLessThanOrEqualTo(65536);
        output.append("STDERR", "b".repeat(100000));
        assertThat(output.mergedOutput().getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(131072);
    }
}
