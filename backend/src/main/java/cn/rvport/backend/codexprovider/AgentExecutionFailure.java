package cn.rvport.backend.codexprovider;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** 只从执行事实和受管 CLI 的终态结构分类，公共字段完全由白名单生成。 */
public final class AgentExecutionFailure {
    private AgentExecutionFailure() { }
    private static final Pattern DSH_TERMINAL = Pattern.compile("\\Adsh: (AUTH|INVALID_REQUEST|CONTEXT_WINDOW_EXCEEDED|QUOTA_EXCEEDED|RATE_LIMIT|SERVER|TRANSPORT|TIMEOUT): [^\\r\\n]*\\z");
    public static Map<String,Object> describe(CodexProcessResult result, String agent, AgentCliIdentity identity, String route) {
        var map = new LinkedHashMap<String,Object>();
        map.put("agentType", agent); map.put("cliVersion", identity.version()); map.put("versionSource", identity.source());
        map.put("route", route); map.put("phase", "EXECUTE");
        var measured = result == null ? null : result.diagnostics();
        map.put("exitCode", measured == null ? null : measured.processExitCode());
        map.put("exitCodeOrigin", result == null ? "NOT_STARTED" : measured == null ? "UNKNOWN" : measured.exitCodeOrigin());
        map.put("timedOut", result != null && result.timedOut());
        map.put("cleanup", measured == null ? "UNKNOWN" : measured.cleanupComplete() ? "COMPLETE" : "INCOMPLETE");
        map.put("budgetMs", measured == null ? null : measured.budgetMs());
        map.put("executionMs", measured == null ? null : measured.executionMs());
        map.put("cleanupMs", measured == null ? null : measured.cleanupMs());
        map.put("totalMs", measured == null ? null : measured.totalMs());
        map.put("stdout", measured == null ? null : measured.stdout()); map.put("stderr", measured == null ? null : measured.stderr());
        String signal = measured == null ? "UNKNOWN" : measured.controlledSignal();
        String source = "UNKNOWN".equals(signal) ? "UNKNOWN" : "CONTROL_CHANNEL";
        String category = "UNKNOWN", component = "UNKNOWN";
        String bridgeReason = "OPENCODEX".equals(route) ? ControlledAgentStatus.reason(signal) : null;
        if (result == null) { category = "CONFIGURATION"; component = "AGENT_START"; signal = "PROCESS_START_FAILED"; source = "BACKEND"; }
        else if (bridgeReason != null) {
            category = "INVALID_REQUEST"; component = "BRIDGE_ADMISSION";
            map.put("phase", "REQUEST_ADMISSION"); map.put("reasonCode", bridgeReason);
            if (!measured.cleanupComplete()) map.put("secondaryFailures", java.util.List.of("CLEANUP"));
        }
        else if (measured != null && !measured.cleanupComplete()) { category = "CLEANUP"; component = "CLEANUP"; signal = "CLEANUP_INCOMPLETE"; source = "BACKEND"; }
        else if (result.timedOut()) { category = "TIMEOUT"; component = "EXECUTION"; signal = "EXECUTION_DEADLINE"; source = "BACKEND"; }
        else if ("REPORT_AI_SANDBOX_UNAVAILABLE".equals(signal)) { category = "SANDBOX"; component = "SANDBOX"; }
        else if (signal.startsWith("AGENT_SUPERVISOR_")) { category = "CONFIGURATION"; component = "AGENT_START"; }
        else if (measured != null && (measured.stdinFailed() || measured.stdout() != null && !measured.stdout().captureComplete()
                || measured.stderr() != null && !measured.stderr().captureComplete())) { category = "PROCESS_IO"; component = "PROCESS_IO"; signal = "PROCESS_IO_FAILED"; source = "BACKEND"; }
        else if ("DEEPSEEK_HARNESS".equals(agent) && "MANIFEST_VERIFIED".equals(identity.source()) && "0.1.0-rc.8".equals(identity.version())
                && result.exitCode() == 1 && result.stderr() != null) {
            // 固定 headless 的最后一行由 turn/end.error.code 产生；不解析正文中的状态数字。
            String terminal = result.stderr().stripTrailing();
            terminal = terminal.substring(terminal.lastIndexOf('\n') + 1);
            // 缺失中段或多个终态前缀时不能排除上游正文伪造，保守保持 UNKNOWN。
            boolean intact=(measured==null || measured.stderr()==null || !measured.stderr().truncated())
                    && result.stderr().lines().filter(line->line.startsWith("dsh: ")).count()==1;
            var match = DSH_TERMINAL.matcher(intact?terminal:"");
            if (match.matches()) {
                signal = match.group(1); source = "DSH_HEADLESS_TERMINAL"; component = "MODEL_REQUEST";
                category = switch(signal) {
                    case "AUTH" -> "AUTHENTICATION";
                    case "INVALID_REQUEST", "CONTEXT_WINDOW_EXCEEDED", "QUOTA_EXCEEDED" -> "INVALID_REQUEST";
                    case "RATE_LIMIT" -> "RATE_LIMIT";
                    case "SERVER" -> "SERVICE_UNAVAILABLE";
                    case "TRANSPORT" -> "NETWORK";
                    default -> "TIMEOUT";
                };
            }
        }
        boolean retryable = !java.util.Set.of("CONFIGURATION", "SANDBOX", "AUTHENTICATION", "INVALID_REQUEST", "CLEANUP").contains(category);
        String code = "BRIDGE_ADMISSION".equals(component) ? "REPORT_AI_BRIDGE_REQUEST_INVALID" : "SANDBOX".equals(category) ? "REPORT_AI_SANDBOX_UNAVAILABLE" : result != null && result.timedOut() ? "REPORT_AI_TIMEOUT" : "REPORT_AI_EXECUTION_FAILED";
        map.put("errorCode", code); map.put("component", component); map.put("category", category);
        map.put("observedSignal", signal); map.put("signalSource", source); map.put("retryable", retryable);
        String chinese = switch(category) {
            case "CONFIGURATION" -> "Agent 启动或配置失败";
            case "SANDBOX" -> "报告 AI 执行沙箱不可用";
            case "AUTHENTICATION" -> "Agent 报告模型认证失败";
            case "INVALID_REQUEST" -> "Agent 报告模型请求或额度不满足要求";
            case "RATE_LIMIT" -> "Agent 报告模型请求受到限流";
            case "SERVICE_UNAVAILABLE" -> "Agent 报告模型服务暂时不可用";
            case "NETWORK" -> "Agent 报告模型连接中断";
            case "TIMEOUT" -> "Agent 执行或模型请求超时";
            case "PROCESS_IO" -> "Agent 进程输入输出未完整完成";
            case "CLEANUP" -> "Agent 进程清理未完成";
            default -> "Agent 执行失败，尚无可信根因证据";
        };
        map.put("message", "BRIDGE_ADMISSION".equals(component) ? "Agent 请求未通过桥接准入校验，请检查运行时兼容性" : chinese);
        map.put("messageEn", "BRIDGE_ADMISSION".equals(component) ? "Agent request rejected by bridge admission; check runtime compatibility" : "Agent execution failure: " + category + "; only observed facts are recorded");
        map.put("recoveryAction", retryable ? "BOUNDED_RETRY" : "CHECK_CONFIGURATION_OR_RUNTIME");
        map.put("recoveryMessage", retryable ? "在剩余次数及累计预算内恢复；持续失败时检查安全诊断" : "检查个人模型配置或执行环境后手动重新发起");
        map.put("recoveryMessageEn", retryable ? "Resume within remaining attempts and cumulative budget; inspect diagnostics if persistent" : "Check personal model configuration or execution environment before starting a new task");
        return Collections.unmodifiableMap(map);
    }
}
