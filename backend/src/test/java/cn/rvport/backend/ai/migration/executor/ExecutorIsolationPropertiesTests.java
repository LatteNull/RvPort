package cn.rvport.backend.ai.migration.executor;

import static org.assertj.core.api.Assertions.*;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ExecutorIsolationPropertiesTests {
    @Test void defaultsAndExplicitBoundaryLimits() {
        assertThat(ExecutorIsolationProperties.defaults()).isEqualTo(new ExecutorIsolationProperties("bridge",2048,2.0,256));
        var minimal = new ExecutorIsolationProperties("local-test-network",128,.25,16);
        var maximal = new ExecutorIsolationProperties("none",8192,4.0,1024);
        assertThat(new ExecutorContainerProperties(null,null,null).isolation()).isEqualTo(ExecutorIsolationProperties.defaults());
        var command=ExecutorContainerCommandFactory.runCommand("img","name",Path.of("/worker"),Path.of("/host"),Map.of(),Map.of(),minimal);
        assertThat(command).containsSubsequence("--network","local-test-network","--memory","128m","--cpus","0.25","--pids-limit","16");
        assertThat(maximal.network()).isEqualTo("none");
    }
    @Test void rejectsHostNetworkUnboundedResourcesAndMountOptionInjection() {
        for(String network:new String[]{"host","","x y","a".repeat(129)})
            assertThatIllegalArgumentException().isThrownBy(()->new ExecutorIsolationProperties(network,null,null,null));
        for(int memory:new int[]{127,8193})
            assertThatIllegalArgumentException().isThrownBy(()->new ExecutorIsolationProperties(null,memory,null,null));
        for(double cpus:new double[]{Double.NaN,Double.POSITIVE_INFINITY,.24,4.01})
            assertThatIllegalArgumentException().isThrownBy(()->new ExecutorIsolationProperties(null,null,cpus,null));
        for(int pids:new int[]{15,1025})
            assertThatIllegalArgumentException().isThrownBy(()->new ExecutorIsolationProperties(null,null,null,pids));
        for(String path:new String[]{"/a,b","/a\nb","/a\rb"})
            assertThatIllegalArgumentException().isThrownBy(()->ExecutorContainerCommandFactory.runCommand("img","name",Path.of(path),Map.of(),Map.of()));
    }
}
