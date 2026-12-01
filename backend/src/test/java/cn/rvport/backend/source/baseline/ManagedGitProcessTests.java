package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ManagedGitProcessTests {
    final ManagedGitProcess git=new ManagedGitProcess();
    @Test void boundedProcessReturnsBytesAndDoesNotExposeStderr() {
        assertThat(new String(git.run(null,null,1024,"--version"),StandardCharsets.UTF_8)).startsWith("git version");
        assertThatThrownBy(()->git.run(null,null,1024,"not-a-command-private-secret"))
                .hasMessage("SOURCE_GIT_FAILED").hasMessageNotContaining("private-secret");
        assertThatThrownBy(()->git.run(null,null,1,"--version")).hasMessage("SOURCE_GIT_OUTPUT_TOO_LARGE");
    }
    @Test void enforcesDeadlineAndValidatesBudgets() {
        // 测试拥有的 alias 仅用于确定性超时，不来自被分析仓库。
        assertThatThrownBy(()->git.run(null,null,1024,Duration.ofMillis(20),"-c","alias.slow=!sleep 1","slow"))
                .hasMessage("SOURCE_GIT_TIMEOUT");
        assertThatThrownBy(()->git.run(null,null,0,"--version")).hasMessage("SOURCE_GIT_BUDGET_INVALID");
        assertThatThrownBy(()->git.run(null,null,1,Duration.ZERO,"--version")).hasMessage("SOURCE_GIT_BUDGET_INVALID");
        assertThatThrownBy(()->git.run(null,null,1,Duration.ofSeconds(-1),"--version")).hasMessage("SOURCE_GIT_BUDGET_INVALID");
    }
}
