package cn.rvport.backend.codexprovider;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

@Component
public class DefaultCodexProcessRunner implements CodexProcessRunner {


    // 管道读取会阻塞；独立虚拟线程避免占满 common pool 后标准输入无法写入。
    private static final Executor PROCESS_IO_EXECUTOR = Thread::startVirtualThread;

    @Override
    public CodexProcessResult run(
            List<String> command,
            Map<String, String> environment,
            String standardInput,
            Path workingDirectory,
            Duration timeout
    ) throws IOException, InterruptedException {
        ExecutionBudget execution = new ExecutionBudget(timeout);
        Path supervisor = null, sandbox = null, status = null;
        try {
            supervisor = java.nio.file.Files.createTempFile("rvport-agent-supervisor-", ".py");
            status = java.nio.file.Files.createTempFile("rvport-agent-status-", ".txt");
            try (var resource = DefaultCodexProcessRunner.class.getResourceAsStream("/agentruntime/agent_process_supervisor.py")) {
                if (resource == null) { throw new IOException("Agent supervisor resource unavailable"); }
                java.nio.file.Files.copy(resource, supervisor, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            List<String> supervised = new ArrayList<>(List.of("python3", supervisor.toString()));
            if(environment.containsKey("RVPORT_REPORT_REVIEW_SANDBOX")) {
                sandbox=java.nio.file.Files.createTempFile("rvport-report-sandbox-", ".py");
                try(var resource=DefaultCodexProcessRunner.class.getResourceAsStream("/agentruntime/report_review_sandbox.py")) {
                    if(resource==null) throw new IOException("Report sandbox resource unavailable");
                    java.nio.file.Files.copy(resource,sandbox,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                supervised.add("python3"); supervised.add(sandbox.toString());
            }
            supervised.addAll(command);
            var controlled = new java.util.HashMap<>(environment);
            controlled.put("RVPORT_AGENT_STATUS_PATH", status.toString());
            return runSupervised(supervised, controlled, standardInput, workingDirectory, timeout, execution, status);
        } finally {
            removeTemporary(supervisor); removeTemporary(sandbox); removeTemporary(status);
        }
    }

    private CodexProcessResult runSupervised(List<String> command, Map<String, String> environment, String standardInput,
            Path workingDirectory, Duration timeout, ExecutionBudget execution, Path status) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(workingDirectory.toFile());
        builder.environment().putAll(environment);
        Process process;
        try {process = builder.start();}
        catch(IOException start) {throw new AgentProcessException(true);}
        OwnedProcessTree tree = new OwnedProcessTree(process.toHandle());
        BoundedProcessOutput collector = new BoundedProcessOutput();
        CompletableFuture<Void> stdoutFuture = readAsync(process.getInputStream(), "STDOUT", collector);
        CompletableFuture<Void> stderrFuture = readAsync(process.getErrorStream(), "STDERR", collector);
        AtomicReference<IOException> stdinFailure = new AtomicReference<>();
        CompletableFuture<Void> stdinFuture = writeAsync(process.getOutputStream(), standardInput, stdinFailure);
        boolean finished = false;
        long executionMs;
        ExecutionBudget cleanup;
        boolean interrupted = false;
        try {
            while (!execution.expired()) {
                tree.capture();
                if (process.waitFor(Math.min(execution.remaining().toNanos(), 20_000_000), TimeUnit.NANOSECONDS)) {
                    finished = true;
                    break;
                }
            }
        } catch (InterruptedException ex) {
            interrupted = true;
            throw ex;
        } finally {
            executionMs = TimeUnit.NANOSECONDS.toMillis(execution.elapsedNanos());
            cleanup = new ExecutionBudget(Duration.ofSeconds(2));
            try {
                if (process.isAlive()) { process.destroy(); }
                while (tree.alive() && !cleanup.expired()) {
                    tree.capture();
                    TimeUnit.NANOSECONDS.sleep(Math.min(cleanup.remaining().toNanos(), 10_000_000));
                }
                join(stdinFuture, cleanup);
                join(stdoutFuture, cleanup);
                join(stderrFuture, cleanup);
            } catch (InterruptedException ex) {
                interrupted = true;
                throw ex;
            } finally {
                if (tree.alive()) { tree.terminate(cleanup); }
                close(process.getOutputStream());
                close(process.getInputStream());
                close(process.getErrorStream());
                stdinFuture.cancel(true);
                stdoutFuture.cancel(true);
                stderrFuture.cancel(true);
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        String signal=controlledSignal(status);
        ProcessExecutionDiagnostics diagnostics = new ProcessExecutionDiagnostics(timeout.toMillis(), executionMs,
                TimeUnit.NANOSECONDS.toMillis(cleanup.elapsedNanos()),
                TimeUnit.NANOSECONDS.toMillis(execution.elapsedNanos()), !tree.alive()
                        && !signal.equals("AGENT_SUPERVISOR_CLEANUP_INCOMPLETE"), process.isAlive() ? null : process.exitValue(), "SUPERVISOR", stdinFailure.get() != null, collector.capture("STDOUT"), collector.capture("STDERR"), signal);
        if (!finished) {
            return new CodexProcessResult(-1, true, collector.text("STDOUT"), collector.text("STDERR"), collector.mergedOutput(), diagnostics);
        }
        if (stdinFailure.get() != null) {
            collector.append("STDERR", "Agent stdin write failed");
            return new CodexProcessResult(-1, false, collector.text("STDOUT"), collector.text("STDERR"), collector.mergedOutput(), diagnostics);
        }
        return new CodexProcessResult(process.exitValue(), false, collector.text("STDOUT"), collector.text("STDERR"), collector.mergedOutput(), diagnostics);
    }

    private CompletableFuture<Void> writeAsync(OutputStream stream, String standardInput, AtomicReference<IOException> failure) {
        return CompletableFuture.runAsync(() -> {
            try (stream) {
                if (standardInput != null) {
                    stream.write(standardInput.getBytes(StandardCharsets.UTF_8));
                    stream.flush();
                }
            } catch (IOException ex) {
                failure.set(ex);
            }
        }, PROCESS_IO_EXECUTOR);
    }

    static String controlledSignal(Path status) {
        try (var input = java.nio.file.Files.newInputStream(status)) {
            String value = new String(input.readNBytes(1024), StandardCharsets.US_ASCII);
            return value.lines().filter(java.util.Set.of("AGENT_SUPERVISOR_START_FAILED", "AGENT_SUPERVISOR_UNAVAILABLE",
                    "AGENT_SUPERVISOR_COMMAND_REQUIRED", "AGENT_SUPERVISOR_CLEANUP_INCOMPLETE", "REPORT_AI_SANDBOX_UNAVAILABLE")::contains)
                    .reduce((first, last) -> last).orElse("UNKNOWN");
        } catch(IOException unavailable) {return "UNKNOWN";}
    }

    static void removeTemporary(Path path) {
        if(path==null)return;
        try {java.nio.file.Files.deleteIfExists(path);}
        catch(IOException failure) {
            org.slf4j.LoggerFactory.getLogger(DefaultCodexProcessRunner.class).warn("Agent temporary control file cleanup failed; execution facts retained");
        }
    }

    private void close(java.io.Closeable stream) {
        try {stream.close();} catch(IOException ignored) {
            // 退出/截止时间/采集完成元数据仍然返回；关闭错误不能取代主要执行事实。
        }
    }

    private CompletableFuture<Void> readAsync(java.io.InputStream stream, String label, BoundedProcessOutput collector) {
        return CompletableFuture.runAsync(() -> {
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                char[] buffer = new char[1024];
                Character pendingHighSurrogate = null;
                int read;
                while ((read = reader.read(buffer)) >= 0) {
                    StringBuilder text = new StringBuilder(read + 1);
                    if (pendingHighSurrogate != null) {
                        text.append(pendingHighSurrogate);
                        pendingHighSurrogate = null;
                    }
                    text.append(buffer, 0, read);
                    if (!text.isEmpty() && Character.isHighSurrogate(text.charAt(text.length() - 1))) {
                        pendingHighSurrogate = text.charAt(text.length() - 1);
                        text.setLength(text.length() - 1);
                    }
                    collector.append(label, text.toString());
                }
                if (pendingHighSurrogate != null) {
                    collector.append(label, String.valueOf(pendingHighSurrogate));
                }
                collector.complete(label);
            } catch (IOException ex) {
                // 读取进程输出失败时保留已有输出，由调用方根据退出码处理。
            }
        }, PROCESS_IO_EXECUTOR);
    }

    private void join(CompletableFuture<Void> future, ExecutionBudget cleanup) throws InterruptedException {
        try {
            future.get(cleanup.remaining().toNanos(), TimeUnit.NANOSECONDS);
        } catch (ExecutionException | java.util.concurrent.TimeoutException ex) {
            // 超时或读取异常不阻断进程结果返回。
        }
    }

}
