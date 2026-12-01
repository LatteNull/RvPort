package cn.rvport.backend.ai.migration.executor;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ExecutorOwnershipTests {
    @Test void discoveryFiltersOwnershipAndNetworkAndBoundsResults() throws Exception {
        var cli=mock(ExecutorContainerService.ProcessDockerCli.class,withSettings().mockMaker(org.mockito.MockMakers.INLINE).defaultAnswer(CALLS_REAL_METHODS));
        var handle=mock(ExecutorContainerService.DockerCli.ProcessHandle.class);
        doReturn(handle).when(cli).start(anyList());
        when(handle.waitFor(eq(Duration.ofSeconds(5)),any(),any())).thenAnswer(call->{
            StringBuilder out=call.getArgument(1);out.append("\n ");
            for(int n=0;n<1100;n++)out.append("\nrvport-executor-").append(n);return true;
        });
        assertThat(cli.ownedNames("isolated-network")).hasSize(1000).startsWith("rvport-executor-0");
        verify(cli).start(List.of("docker","ps","-a","--filter","label=rvport.role=ai-executor",
                "--filter","label=rvport.executor.network=isolated-network","--format","{{.Names}}"));
        verify(handle).abort();
    }
    @ParameterizedTest @ValueSource(strings={"timeout","nonzero","interrupted","io"})
    void failedDiscoveryNeverClaimsContainersAndAlwaysStopsProcess(String scenario)throws Exception {
        var cli=mock(ExecutorContainerService.ProcessDockerCli.class,withSettings().mockMaker(org.mockito.MockMakers.INLINE).defaultAnswer(CALLS_REAL_METHODS));
        var handle=mock(ExecutorContainerService.DockerCli.ProcessHandle.class);doReturn(handle).when(cli).start(anyList());
        when(handle.waitFor(any(),any(),any())).thenReturn(!scenario.equals("timeout"));
        when(handle.exitValue()).thenReturn(1);
        if(scenario.equals("interrupted"))when(handle.waitFor(any(),any(),any())).thenThrow(new InterruptedException());
        if(scenario.equals("io"))when(handle.waitFor(any(),any(),any())).thenThrow(new IOException());
        if(scenario.equals("interrupted")||scenario.equals("io"))assertThatThrownBy(()->cli.ownedNames("isolated")).isInstanceOf(Exception.class);
        else assertThat(cli.ownedNames("isolated")).isEmpty();
        verify(handle).abort();
    }
    @ParameterizedTest @ValueSource(strings={"owned","wrong-label","nonzero","timeout","io","interrupt"})
    void inspectRequiresMatchingLabelAndNameAndBoundsWait(String scenario)throws Exception {
        String name="rvport-executor-"+UUID.randomUUID();var process=mock(Process.class);
        when(process.waitFor(5,TimeUnit.SECONDS)).thenReturn(!scenario.equals("timeout"));
        when(process.isAlive()).thenReturn(scenario.equals("timeout"));
        when(process.exitValue()).thenReturn(scenario.equals("nonzero")?1:0);
        when(process.getInputStream()).thenReturn(new ByteArrayInputStream((scenario.equals("wrong-label")?"foreign|"+name:"ai-executor|"+name).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        if(scenario.equals("interrupt"))when(process.waitFor(5,TimeUnit.SECONDS)).thenThrow(new InterruptedException());
        var inspector=mock(ExecutorContainerService.ProcessDockerCli.Inspector.class);
        if(scenario.equals("io"))when(inspector.start(name)).thenThrow(new IOException());else when(inspector.start(name)).thenReturn(process);
            try {
                var cli=new ExecutorContainerService.ProcessDockerCli(inspector);
                assertThat(cli.ownsContainer("foreign-container")).isFalse();verifyNoInteractions(inspector);
                assertThat(cli.ownsContainer(name)).isEqualTo(scenario.equals("owned"));
                assertThat(Thread.currentThread().isInterrupted()).isEqualTo(scenario.equals("interrupt"));
                if(scenario.equals("timeout"))verify(process).destroyForcibly();
            } finally {Thread.interrupted();}
    }
}
