package cn.rvport.backend.codexprovider;

import static org.assertj.core.api.Assertions.assertThat;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AgentCliIdentityTests {
    @TempDir Path root;
    @Test void verifiesManifestLockPackageAndActualExecutableTogether() throws Exception {
        Path pkg=Files.createDirectories(root.resolve("node_modules/@deepseek-ai/dsh"));
        Path bin=Files.writeString(pkg.resolve("bin.js"),"fixture");
        Files.writeString(pkg.resolve("package.json"),"{\"version\":\"0.1.0-rc.8\",\"bin\":{\"dsh\":\"bin.js\"}}");
        Files.writeString(root.resolve("package-lock.json"),"{\"packages\":{\"node_modules/@deepseek-ai/dsh\":{\"version\":\"0.1.0-rc.8\",\"integrity\":\"test\"}}}");
        Files.writeString(root.resolve("installed-manifest.json"),"[{\"path\":\"node_modules/@deepseek-ai/dsh\",\"version\":\"0.1.0-rc.8\",\"integrity\":\"test\"}]");
        assertThat(AgentCliIdentity.resolve(root,"DEEPSEEK_HARNESS",bin.toString()).source()).isEqualTo("MANIFEST_VERIFIED");
        Files.writeString(pkg.resolve("package.json"),"{\"version\":\"other\",\"bin\":\"bin.js\"}");
        assertThat(AgentCliIdentity.resolve(root,"DEEPSEEK_HARNESS",bin.toString())).isEqualTo(AgentCliIdentity.unknown());
        assertThat(AgentCliIdentity.resolve(root,"DEEPSEEK_HARNESS",Files.writeString(root.resolve("dsh"),"fake").toString())).isEqualTo(AgentCliIdentity.unknown());
        assertThat(AgentCliIdentity.resolve(root,"DEEPSEEK_HARNESS","dsh")).isEqualTo(AgentCliIdentity.unknown());
        assertThat(AgentCliIdentity.resolve(root,"DEEPSEEK_HARNESS",null)).isEqualTo(AgentCliIdentity.unknown());
        assertThat(AgentCliIdentity.resolve(root,"UNKNOWN","dsh")).isEqualTo(AgentCliIdentity.unknown());
        assertThat(AgentCliIdentity.resolve("DEEPSEEK_HARNESS","/nonexistent")).isEqualTo(AgentCliIdentity.unknown());
    }
}
