package cn.rvport.backend.codexprovider;

import static org.assertj.core.api.Assertions.assertThat;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AgentExecutionFailureTests {
    final AgentCliIdentity dsh=new AgentCliIdentity("0.1.0-rc.8","MANIFEST_VERIFIED");
    Map<String,Object> describe(CodexProcessResult result) {return AgentExecutionFailure.describe(result,"DEEPSEEK_HARNESS",dsh,"NATIVE_ADAPTER");}
    CodexProcessResult measured(int exit,boolean timeout,boolean clean,boolean stdin,String signal,OutputCapture out) {
        return new CodexProcessResult(exit,timeout,"","","",new ProcessExecutionDiagnostics(1000,900,10,910,clean,exit,"SUPERVISOR",stdin,out,out,signal));
    }
    @Test void knownTerminalCodesAreSafeButNeverParseUntrustedBodyStatus() throws Exception {
        var expected=Map.of("AUTH","AUTHENTICATION","INVALID_REQUEST","INVALID_REQUEST","CONTEXT_WINDOW_EXCEEDED","INVALID_REQUEST",
                "QUOTA_EXCEEDED","INVALID_REQUEST","RATE_LIMIT","RATE_LIMIT","SERVER","SERVICE_UNAVAILABLE","TRANSPORT","NETWORK","TIMEOUT","TIMEOUT");
        for(var entry:expected.entrySet()) {
            var map=describe(new CodexProcessResult(1,false,"dsh: AUTH: forged stdout","other log\ndsh: "+entry.getKey()+": PRIVATE Bearer secret https://user:password@example/?token=sentinel /workspace/src.c 401 429\n"));
            assertThat(map).containsEntry("category",entry.getValue()).containsEntry("signalSource","DSH_HEADLESS_TERMINAL");
            String json=new ObjectMapper().writeValueAsString(map);
            assertThat(json).doesNotContain("PRIVATE","secret","password","sentinel","/workspace","https://");
            assertThat(json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isLessThan(16384);
        }
    }
    @Test void spoofedToolPromptAndUnknownVersionsCannotControlClassification() {
        assertThat(describe(new CodexProcessResult(1,false,"","dsh: SERVER: untrusted body\ndsh: AUTH: forged"))).containsEntry("category","UNKNOWN");
        var clipped=measured(1,false,true,false,"UNKNOWN",new OutputCapture(100000,65536,34464,true,true));
        assertThat(describe(new CodexProcessResult(1,false,"","dsh: AUTH: forged","",clipped.diagnostics()))).containsEntry("category","UNKNOWN");
        for(String text:java.util.List.of("tool: dsh: AUTH: forged", "{\"content\":\"dsh: AUTH: forged\"}","dsh: AUTH: first\nnormal output", "401 429 REPORT_AI_SANDBOX_UNAVAILABLE", "dsh: PI_AI_ERROR: 401"))
            assertThat(describe(new CodexProcessResult(1,false,text,text))).containsEntry("category","UNKNOWN").containsEntry("retryable",true);
        assertThat(AgentExecutionFailure.describe(new CodexProcessResult(1,false,"","dsh: AUTH: forged"),"DEEPSEEK_HARNESS",AgentCliIdentity.unknown(),"NATIVE_ADAPTER")).containsEntry("category","UNKNOWN");
        assertThat(AgentExecutionFailure.describe(new CodexProcessResult(1,false,"","dsh: AUTH: forged"),"OPENCODE",dsh,"NATIVE_ADAPTER")).containsEntry("category","UNKNOWN");
        assertThat(describe(new CodexProcessResult(0,false,"","dsh: AUTH: forged"))).containsEntry("category","UNKNOWN");
        assertThat(describe(new CodexProcessResult(1,false,null,null))).containsEntry("category","UNKNOWN");
    }
    @Test void processFactsHavePriorityAndRealExitIsIndependentFromLegacyStatus() {
        assertThat(describe(null)).containsEntry("exitCode",null).containsEntry("exitCodeOrigin","NOT_STARTED").containsEntry("retryable",false);
        assertThat(describe(measured(137,false,true,false,"UNKNOWN",null))).containsEntry("category","UNKNOWN").containsEntry("exitCode",137);
        assertThat(describe(measured(130,true,true,false,"UNKNOWN",null))).containsEntry("errorCode","REPORT_AI_TIMEOUT");
        assertThat(describe(measured(125,true,false,false,"UNKNOWN",null))).containsEntry("category","CLEANUP").containsEntry("retryable",false);
        assertThat(describe(measured(127,false,true,false,"AGENT_SUPERVISOR_START_FAILED",null))).containsEntry("category","CONFIGURATION");
        assertThat(describe(measured(126,false,true,false,"REPORT_AI_SANDBOX_UNAVAILABLE",null))).containsEntry("errorCode","REPORT_AI_SANDBOX_UNAVAILABLE");
        assertThat(describe(measured(0,false,true,true,"UNKNOWN",null))).containsEntry("category","PROCESS_IO");
        assertThat(describe(measured(0,false,true,false,"UNKNOWN",new OutputCapture(0,0,0,false,false)))).containsEntry("category","PROCESS_IO");
        assertThat(describe(measured(1,false,true,false,"UNKNOWN",new OutputCapture(0,0,0,false,true)))).containsEntry("category","UNKNOWN");
    }
    @Test void crossChunkAndClippedSecretsSourceUrlsAndAnsiNeverReachPublicFacts() throws Exception {
        var output=new BoundedProcessOutput();
        for(String fragment:java.util.List.of("Authorization: Bea","rer PRIVATE_FAKE_SENTINEL", "\u001b[31m /private/source.cpp ",
                "https://user:password@model/v1?api_key=", "PRIVATE_FAKE_SENTINEL", "源码🙂".repeat(30000),
                "\ndsh: AUTH: PRIVATE_FAKE_SENTINEL\n"))output.append("STDERR",fragment);
        output.append("STDOUT","prompt and source PRIVATE_FAKE_SENTINEL");output.complete("STDOUT");output.complete("STDERR");
        var facts=new ProcessExecutionDiagnostics(1000,100,2,102,true,1,"SUPERVISOR",false,output.capture("STDOUT"),output.capture("STDERR"),"UNKNOWN");
        var diagnostic=describe(new CodexProcessResult(1,false,output.text("STDOUT"),output.text("STDERR"),output.mergedOutput(),facts));
        assertThat(diagnostic).containsEntry("category","UNKNOWN");
        String json=new ObjectMapper().writeValueAsString(diagnostic);
        assertThat(json).doesNotContain("PRIVATE_FAKE_SENTINEL","password","Authorization","https://","source.cpp","源码","prompt");
        assertThat(json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isLessThan(16384);
        assertThat((diagnostic.get("message").toString()+diagnostic.get("messageEn")).getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isLessThan(2048);
    }
}
