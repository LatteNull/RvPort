package cn.rvport.backend.ai.migration;

import cn.rvport.backend.task.RvPortTaskTypes;
import cn.rvport.backend.worker.TaskExecutionContext;
import cn.rvport.backend.worker.TaskHandler;
import cn.rvport.backend.worker.TaskHandlerResult;
import org.springframework.stereotype.Component;

/** 构建验证任务入口：handle 委托 VerifyRuntime，任务框架经 taskType 自动注册。 */
@Component
public class AiMigrationVerifyHandler implements TaskHandler {

    private final AiMigrationVerifyRuntime verifyRuntime;

    public AiMigrationVerifyHandler(AiMigrationVerifyRuntime verifyRuntime) {
        this.verifyRuntime = verifyRuntime;
    }

    @Override
    public String taskType() {
        return RvPortTaskTypes.AI_MIGRATION_VERIFY;
    }

    @Override
    public TaskHandlerResult handle(TaskExecutionContext context) {
        verifyRuntime.verify(context.input(AiMigrationVerifyInput.class), context);
        return TaskHandlerResult.success("构建验证完成");
    }
}
