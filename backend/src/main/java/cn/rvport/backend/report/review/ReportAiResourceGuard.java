package cn.rvport.backend.report.review;

import cn.rvport.backend.worker.TaskExecutionContext;
import java.io.IOException;
import java.nio.file.*;
import java.util.concurrent.*;

/** 子进程运行期间监测全部实际文件（包括运行缓存），超额中断并等待进程树回收。 */
final class ReportAiResourceGuard {
    private ReportAiResourceGuard(){ }
    static <T> T execute(Path workspace,ReportAiBudget budget,TaskExecutionContext context,Callable<T> operation) throws IOException,InterruptedException {
        check(workspace,budget);
        try(var executor=Executors.newSingleThreadExecutor(Thread.ofVirtual().name("report-ai-execution").factory())) {
            Future<T> pending=executor.submit(operation);
            try {
                while(true) {
                    context.throwIfCancellationRequested();
                    try {T result=pending.get(250,TimeUnit.MILLISECONDS);check(workspace,budget);return result;}
                    catch(TimeoutException waiting){check(workspace,budget);}
                    catch(ExecutionException failed) {
                        if(failed.getCause() instanceof IOException io)throw io;
                        if(failed.getCause() instanceof InterruptedException interrupted)throw interrupted;
                        if(failed.getCause() instanceof RuntimeException runtime)throw runtime;
                        throw new IOException("REPORT_AI_EXECUTION_FAILED");
                    }
                }
            } finally {pending.cancel(true);executor.shutdownNow();}
            // Executor.close 等待 adapter 的 finally 回收进程树后才允许调用者清理 workspace。
        }
    }
    static void check(Path workspace,ReportAiBudget budget) throws IOException {
        long total=0,output=0,count=0;
        try(var paths=Files.walk(workspace)) {
            var iterator=paths.iterator();
            while(iterator.hasNext()) {
                Path path=iterator.next();if(Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS))continue;
                if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)) {
                    // 临时文件可在枚举后被 CLI 自己删除，重命名竞争不误报输入损坏。
                    if(!Files.exists(path,LinkOption.NOFOLLOW_LINKS))continue;
                    throw ReportAiFailure.invalid("REPORT_AI_INPUT_MODIFIED");
                }
                long size;try{size=Files.size(path);}catch(NoSuchFileException raced){continue;}
                if(++count>200000)throw new ReportAiFailure("REPORT_AI_REVIEW_INPUT_TOO_LARGE","EXECUTION","FILE_COUNT",count,200000,"files",true);
                total=Math.addExact(total,size);if(path.startsWith(workspace.resolve("output")))output=Math.addExact(output,size);
                if(output>budget.maxBatchOutputBytes())throw new ReportAiFailure("REPORT_AI_OUTPUT_LIMIT_EXCEEDED","OUTPUT","OUTPUT",output,budget.maxBatchOutputBytes(),"bytes",true);
                if(total>budget.maxWorkspaceBytes())throw new ReportAiFailure("REPORT_AI_REVIEW_INPUT_TOO_LARGE","EXECUTION","SIZE",total,budget.maxWorkspaceBytes(),"bytes",true);
            }
        }
    }
}
