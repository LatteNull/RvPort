package cn.rvport.backend.source.baseline;

import cn.rvport.backend.worker.TaskExecutionContext;
import cn.rvport.backend.workflow.DomainLatestResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.stereotype.Service;

/** 结果保留固定输入事实；工作区变化只影响其当前资格，不丢弃已完成的历史分析。 */
@Service
public class SourceAnalysisFacts {
    private final SourceWorkspaceRepository workspaces;
    private final SourceWorkspaceQueryService queries;
    private final ObjectMapper mapper;
    public SourceAnalysisFacts(SourceWorkspaceRepository workspaces,SourceWorkspaceQueryService queries,ObjectMapper mapper) {
        this.workspaces=workspaces;this.queries=queries;this.mapper=mapper;
    }
    public <T> DomainLatestResponse<T> latest(DomainLatestResponse<T> response,UUID project,UUID actor) {
        var facts=queries.facts(project,actor);
        boolean current=SourceBaselineEligibility.preservesResults(facts) && response.context()!=null
                && Objects.equals(Objects.toString(response.context().sourceRevisionId(),null),Objects.toString(facts.get("baselineRevisionId"),null));
        if(current)return response.withSourceWorkspace(facts);
        return new DomainLatestResponse<>(response.context(),response.result()==null?response.freshness():cn.rvport.backend.workflow.DomainLatestFreshness.STALE,
                response.execution(),response.result(),null,facts);
    }
    /** 调用方必须已经进入实际 attempt 的发布事务；项目锁与确认/候选发布串行化。 */
    public void record(TaskExecutionContext context,UUID source,Map<String,Object> summary) {
        UUID project=context.task().projectId();
        SourceBaselineEligibility.Identity identity;
        try {
            Map<?,?> input=context.input(Map.class);
            identity=mapper.convertValue(input.get("sourceBaseline"),SourceBaselineEligibility.Identity.class);
            if(identity==null || !project.equals(identity.projectId()) || !source.equals(identity.sourceRevisionId()))throw new IllegalArgumentException();
        } catch(IllegalArgumentException|NullPointerException ex) {throw SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED");}
        workspaces.lockProject(project);var current=workspaces.find(project).orElse(null);
        boolean unchanged=current!=null && identity.equals(SourceBaselineEligibility.identity(current));
        Map<String,Object> facts=new LinkedHashMap<>();facts.put("input",identity);
        facts.put("relationshipAtPublication",unchanged?"CONFIRMED_BASELINE":"HISTORICAL_INPUT");
        facts.put("currentHeadAtPublication",current==null?null:current.headCommit());
        facts.put("workspaceVersionAtPublication",current==null?null:current.version());
        facts.put("reasonCode",current==null?"SOURCE_WORKSPACE_UNINITIALIZED":current.blocker());
        summary.put("sourcePublication",facts);
    }
}
