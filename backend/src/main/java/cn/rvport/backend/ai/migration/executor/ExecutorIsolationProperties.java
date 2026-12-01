package cn.rvport.backend.ai.migration.executor;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 动态执行器独立网络与资源上限；禁止共享宿主网络。 */
@ConfigurationProperties("rvport.ai-migration.executor.isolation")
public record ExecutorIsolationProperties(String network, Integer memoryMiB, Double cpus, Integer pidsLimit) {
    public ExecutorIsolationProperties {
        network = network == null ? "bridge" : network;
        memoryMiB = memoryMiB == null ? 2048 : memoryMiB;
        cpus = cpus == null ? 2.0 : cpus;
        pidsLimit = pidsLimit == null ? 256 : pidsLimit;
        if (!network.matches("[a-zA-Z0-9_.-]{1,128}") || "host".equals(network)
                || memoryMiB < 128 || memoryMiB > 8192 || !Double.isFinite(cpus) || cpus < .25 || cpus > 4
                || pidsLimit < 16 || pidsLimit > 1024)
            throw new IllegalArgumentException("AI_MIGRATION_EXECUTOR_ISOLATION_INVALID");
    }
    public static ExecutorIsolationProperties defaults() { return new ExecutorIsolationProperties(null,null,null,null); }
}
