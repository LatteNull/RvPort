package cn.rvport.backend.codexprovider;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

/** 私有状态文件协议；禁止从 Agent 标准输出或标准错误推断此事实。 */
record ControlledAgentStatus(String signal, boolean cleanupIncomplete) {
    static final String PREFIX = "BRIDGE_ADMISSION:";
    static final Set<String> REASONS = Set.of(("MODEL_NOT_ALLOWED CAPABILITY_UNSUPPORTED INSTRUCTIONS_INVALID SERVICE_TIER_UNSUPPORTED "
            + "REASONING_UNSUPPORTED INCLUDE_UNSUPPORTED TOOLS_INVALID TOOL_UNSUPPORTED TOOL_INVALID TOOL_DUPLICATE "
            + "TOOL_SCHEMA_INVALID CUSTOM_TOOL_UNSUPPORTED GRAMMAR_UNSUPPORTED TOOL_CHOICE_INVALID INPUT_INVALID "
            + "ENCRYPTED_INPUT_UNSUPPORTED TOOL_REFERENCE_INVALID TOOL_ARGUMENT_INVALID TOOL_RESULT_MISSING ROLE_INVALID "
            + "INPUT_TYPE_UNSUPPORTED CONTENT_UNSUPPORTED REASONING_ITEM_INVALID REASONING_ENVELOPE_INVALID "
            + "REASONING_ENVELOPE_UNSUPPORTED REASONING_LIMIT BODY_INVALID BODY_LIMIT BODY_INCOMPLETE").split(" "));
    private static final Set<String> LEGACY = Set.of("AGENT_SUPERVISOR_START_FAILED", "AGENT_SUPERVISOR_UNAVAILABLE",
            "AGENT_SUPERVISOR_COMMAND_REQUIRED", "AGENT_SUPERVISOR_CLEANUP_INCOMPLETE", "REPORT_AI_SANDBOX_UNAVAILABLE");
    private static final JsonMapper JSON = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    static ControlledAgentStatus read(Path path) {
        try (var stream = Files.newInputStream(path)) {
            byte[] bytes = stream.readNBytes(16385);
            if (bytes.length > 16384) return new ControlledAgentStatus("UNKNOWN", false);
            return parse(new String(bytes, StandardCharsets.US_ASCII));
        } catch (IOException failure) { return new ControlledAgentStatus("UNKNOWN", false); }
    }

    static ControlledAgentStatus parse(String text) {
        String primary = "UNKNOWN", legacy = "UNKNOWN";
        boolean cleanup = false, invalid = !text.isEmpty() && !text.endsWith("\n");
        for (String line : text.split("\n")) {
            if (line.isEmpty()) continue;
            if (LEGACY.contains(line)) {
                legacy = line;
                cleanup |= line.equals("AGENT_SUPERVISOR_CLEANUP_INCOMPLETE");
                continue;
            }
            try {
                if (line.length() > 1024) { invalid = true; continue; }
                var node = JSON.readTree(line);
                if (node == null || !node.isObject() || node.size() != 4 || !node.path("version").isInt() || node.path("version").intValue() != 1
                        || !node.path("component").asText().equals("BRIDGE_ADMISSION") || !node.path("reasonCode").isTextual()
                        || !REASONS.contains(node.path("reasonCode").textValue()) || !node.path("status").isInt()
                        || !Set.of(400, 413).contains(node.path("status").intValue())) { invalid = true; continue; }
                if (primary.equals("UNKNOWN")) primary = PREFIX + node.path("reasonCode").textValue();
            } catch (IOException failure) { invalid = true; }
        }
        return new ControlledAgentStatus(invalid ? "UNKNOWN" : primary.equals("UNKNOWN") ? legacy : primary, cleanup);
    }

    static String reason(String signal) {
        if (signal == null || !signal.startsWith(PREFIX)) return null;
        String reason = signal.substring(PREFIX.length());
        return REASONS.contains(reason) ? reason : null;
    }
}
