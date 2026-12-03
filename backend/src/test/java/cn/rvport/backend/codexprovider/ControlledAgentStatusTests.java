package cn.rvport.backend.codexprovider;

import static org.assertj.core.api.Assertions.assertThat;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ControlledAgentStatusTests {
    @TempDir Path root;
    String event(String reason) { return "{\"version\":1,\"component\":\"BRIDGE_ADMISSION\",\"reasonCode\":\""+reason+"\",\"status\":400}\n"; }
    @Test void firstReasonSurvivesRepeatedEventsAndSecondaryCleanup() {
        for (String reason : ControlledAgentStatus.REASONS) {
            var status=ControlledAgentStatus.parse(event(reason)+event("BODY_INVALID")+"AGENT_SUPERVISOR_CLEANUP_INCOMPLETE\n");
            assertThat(status.signal()).isEqualTo("BRIDGE_ADMISSION:"+reason);
            assertThat(status.cleanupIncomplete()).isTrue();
            assertThat(ControlledAgentStatus.reason(status.signal())).isEqualTo(reason);
        }
        assertThat(ControlledAgentStatus.parse(event("BODY_LIMIT").replace("400","413")).signal()).isEqualTo("BRIDGE_ADMISSION:BODY_LIMIT");
        assertThat(ControlledAgentStatus.parse("AGENT_SUPERVISOR_START_FAILED\nREPORT_AI_SANDBOX_UNAVAILABLE\n").signal()).isEqualTo("REPORT_AI_SANDBOX_UNAVAILABLE");
        assertThat(ControlledAgentStatus.parse("").signal()).isEqualTo("UNKNOWN");
        assertThat(ControlledAgentStatus.parse("\n").signal()).isEqualTo("UNKNOWN");
        for(String signal:List.of("UNKNOWN","BRIDGE_ADMISSION:PRIVATE"))assertThat(ControlledAgentStatus.reason(signal)).isNull();
        assertThat(ControlledAgentStatus.reason(null)).isNull();
    }
    @Test void malformedUnknownDuplicateTruncatedOrOversizeNeverEstablishPermanentFailure() throws Exception {
        String valid=event("BODY_INVALID");
        for(String invalid:List.of(" ","null","[]","{}","broken","x".repeat(1025),
                valid.replace("1,","2,"),valid.replace("1,","\"1\","),valid.replace("1,","1.0,"),
                valid.replace("BRIDGE_ADMISSION","UNKNOWN"),valid.replace("BODY_INVALID","PRIVATE"),
                valid.replace("\"BODY_INVALID\"","null"),valid.replace("400","401"),valid.replace("400","\"400\""),
                valid.replace("400","400.0"),valid.replace("{","{\"version\":1,"),valid.stripTrailing(),valid+"{}\n",
                valid.replace("{","{\"private\":\"secret\","))) {
            assertThat(ControlledAgentStatus.parse(invalid).signal()).as(invalid).isEqualTo("UNKNOWN");
            assertThat(ControlledAgentStatus.parse(valid+invalid).signal()).as(invalid).isEqualTo("UNKNOWN");
        }
        Path file=root.resolve("control");
        Files.writeString(file,valid+"\n".repeat(16384-valid.length()));
        assertThat(ControlledAgentStatus.read(file).signal()).isEqualTo("BRIDGE_ADMISSION:BODY_INVALID");
        Files.writeString(file,valid+"\n".repeat(16385-valid.length()));
        assertThat(ControlledAgentStatus.read(file).signal()).isEqualTo("UNKNOWN");
        assertThat(ControlledAgentStatus.read(root.resolve("absent")).signal()).isEqualTo("UNKNOWN");
    }
    @Test void trustedRejectionPreservesExitTimeoutAndSecondaryFactsButUntrustedTextDoesNot() {
        var identity=new AgentCliIdentity("0.165.0","MANIFEST_VERIFIED");
        for(boolean clean:List.of(true,false)) {
            var facts=new ProcessExecutionDiagnostics(100,90,10,100,clean,1,"SUPERVISOR",false,null,null,"BRIDGE_ADMISSION:REASONING_ENVELOPE_INVALID");
            var result=new CodexProcessResult(1,true,"PRIVATE","BRIDGE_ADMISSION:BODY_INVALID","PRIVATE",facts);
            var diagnostic=AgentExecutionFailure.describe(result,"CODEX",identity,"OPENCODEX");
            assertThat(diagnostic).containsEntry("errorCode","REPORT_AI_BRIDGE_REQUEST_INVALID")
                    .containsEntry("category","INVALID_REQUEST").containsEntry("component","BRIDGE_ADMISSION")
                    .containsEntry("phase","REQUEST_ADMISSION").containsEntry("retryable",false)
                    .containsEntry("reasonCode","REASONING_ENVELOPE_INVALID").containsEntry("timedOut",true)
                    .containsEntry("exitCode",1).containsEntry("signalSource","CONTROL_CHANNEL");
            if(!clean)assertThat(diagnostic).containsEntry("secondaryFailures",List.of("CLEANUP"));
            assertThat(diagnostic.toString()).doesNotContain("PRIVATE");
            assertThat(AgentExecutionFailure.describe(result,"CODEX",identity,"NATIVE_ADAPTER")).doesNotContainKey("reasonCode");
        }
        assertThat(AgentExecutionFailure.describe(new CodexProcessResult(1,false,"BRIDGE_ADMISSION:BODY_INVALID","BRIDGE_ADMISSION:BODY_INVALID"),
                "CODEX",identity,"OPENCODEX")).containsEntry("category","UNKNOWN").containsEntry("retryable",true);
        var policy=new cn.rvport.backend.worker.TaskRetryPolicy();
        assertThat(policy.shouldRetry("REPORT_AI_BRIDGE_REQUEST_INVALID")).isFalse();
    }
}
