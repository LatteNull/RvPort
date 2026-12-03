package cn.rvport.backend.codexprovider;

import java.io.IOException;

/** 仅保留后端确认的故障阶段，原始 IOException 可能包含路径/输入，因此不挂到公共异常链。 */
public final class AgentProcessException extends IOException {
    private final boolean notStarted;
    public AgentProcessException(boolean notStarted) {
        super(notStarted ? "AGENT_PROCESS_NOT_STARTED" : "REPORT_AI_EXECUTION_FAILED");
        this.notStarted=notStarted;
    }
    public boolean notStarted() {return notStarted;}
}
