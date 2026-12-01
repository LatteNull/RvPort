package cn.rvport.backend.source.baseline;

import cn.rvport.backend.task.TaskEventService;
import cn.rvport.backend.task.TaskEventType;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** 仅复制公开身份字段；不序列化含内部目录的 workspace/session 记录。必须与事实同事务调用。 */
@Service
public class SourceWorkspaceEvents {
    private final TaskEventService events;
    public SourceWorkspaceEvents(TaskEventService events) { this.events=events; }
    public void workspace(SourceWorkspace workspace,UUID task,UUID session,String reason,String reasonEn) {
        var source=snapshot(workspace);if(session!=null)source.put("sessionId",session);
        events.appendSource(workspace.projectId(),task,TaskEventType.SOURCE_WORKSPACE_UPDATED,source,reason,reasonEn);
    }
    public void commit(SourceWorkspace workspace,SourceRepairSession session,String previous) {
        var source=snapshot(workspace);source.put("previousHeadCommit",previous);source.put("sessionId",session.id());
        source.put("origin",session.kind().name());source.put("publishedCommitCount",1);
        events.appendSource(workspace.projectId(),session.taskId(),TaskEventType.SOURCE_COMMIT_UPDATED,source,"源码产生了新提交，请确认分析基线",
                "A new source commit is available; confirm the analysis baseline");
    }
    public void baseline(SourceWorkspace workspace,String previous,UUID confirmation,UUID chain) {
        var source=snapshot(workspace);source.put("previousBaselineCommit",previous);source.put("confirmationId",confirmation);source.put("chainId",chain);
        events.appendSource(workspace.projectId(),null,TaskEventType.SOURCE_BASELINE_UPDATED,source,"源码分析基线已更新","The source analysis baseline was updated");
    }
    private Map<String,Object> snapshot(SourceWorkspace workspace) {
        Map<String,Object> source=new LinkedHashMap<>();source.put("workspaceVersion",workspace.version());source.put("baselineGeneration",workspace.baselineGeneration());
        source.put("baselineCommit",workspace.baselineCommit());source.put("headCommit",workspace.headCommit());
        source.put("baselineRevisionId",workspace.baselineRevisionId());source.put("headRevisionId",workspace.headRevisionId());source.put("state",workspace.state().name());
        return source;
    }
}
