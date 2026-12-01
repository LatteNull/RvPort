package cn.rvport.backend.codexprovider;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** 只认镜像构建时验证过的安装清单及其对应真实入口，不能仅凭可执行文件名宣称版本。 */
public record AgentCliIdentity(String version, String source) {
    public static AgentCliIdentity unknown() { return new AgentCliIdentity("UNKNOWN", "UNKNOWN"); }
    public static AgentCliIdentity resolve(String type, String executable) {
        return resolve(Path.of("/opt/rvport/agent-cli"), type, executable);
    }
    static AgentCliIdentity resolve(Path root, String type, String executable) {
        var packages = Map.of("DEEPSEEK_HARNESS", "@deepseek-ai/dsh", "CODEX", "@openai/codex", "OPENCODE", "opencode-ai");
        if (executable == null || !packages.containsKey(type)) return unknown();
        try {
            String name = packages.get(type), relative = "node_modules/" + name;
            String binary = Map.of("DEEPSEEK_HARNESS", "dsh", "CODEX", "codex", "OPENCODE", "opencode").get(type);
            Path entry = Path.of(executable).isAbsolute() ? Path.of(executable) : Path.of("/usr/local/bin").resolve(executable);
            var mapper = new ObjectMapper();
            var pkg = mapper.readTree(Files.readString(root.resolve(relative + "/package.json")));
            String bin = pkg.path("bin").isTextual() ? pkg.path("bin").asText() : pkg.path("bin").path(binary).asText();
            if (bin.isEmpty() || !entry.toRealPath().equals(root.resolve(relative).resolve(bin).toRealPath())) return unknown();
            var lock = mapper.readTree(Files.readString(root.resolve("package-lock.json"))).path("packages").path(relative);
            for (var installed : mapper.readTree(Files.readString(root.resolve("installed-manifest.json")))) {
                String version = installed.path("version").asText();
                if (relative.equals(installed.path("path").asText()) && version.matches("[0-9A-Za-z.+-]{1,64}")
                        && version.equals(pkg.path("version").asText()) && version.equals(lock.path("version").asText())
                        && !installed.path("integrity").asText().isEmpty() && installed.path("integrity").equals(lock.path("integrity")))
                    return new AgentCliIdentity(version, "MANIFEST_VERIFIED");
            }
        } catch (Exception unavailable) { /* 缺失或非受管入口不猜版本，也不回显路径。 */ }
        return unknown();
    }
}
