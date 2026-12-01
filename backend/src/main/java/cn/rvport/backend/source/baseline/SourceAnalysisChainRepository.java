package cn.rvport.backend.source.baseline;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.jooq.*;
import org.springframework.stereotype.Repository;

@Repository
public class SourceAnalysisChainRepository {
    public enum State { PENDING_KB,KB_RUNNING,PENDING_REPORT,REPORT_RUNNING,SUCCEEDED,FAILED,BLOCKED,SUPERSEDED }
    public record Chain(UUID id,UUID projectId,UUID confirmationId,UUID actorId,long version,State state,
            Map<String,Object> input,Map<String,Object> reportGuard,String reasonCode) { }
    public record Step(String step,UUID taskId,UUID runId,long version,String status) { }
    private final DSLContext dsl;
    private final ObjectMapper mapper;
    public SourceAnalysisChainRepository(DSLContext dsl,ObjectMapper mapper) {this.dsl=dsl;this.mapper=mapper;}
    public Optional<Chain> find(UUID project,UUID id) {
        return dsl.fetchOptional("select * from source_baseline_analysis_chains where project_id=? and id=?",project,id).map(this::chain);
    }
    public List<Chain> pending() {
        return dsl.fetch("select * from source_baseline_analysis_chains where status in ('PENDING_KB','KB_RUNNING','PENDING_REPORT','REPORT_RUNNING') order by updated_at,id limit 100").map(this::chain);
    }
    public Optional<Chain> forReport(UUID project,UUID report) {
        return dsl.fetchOptional("""
                select c.* from source_baseline_analysis_chains c join source_baseline_chain_steps s on s.chain_id=c.id
                where c.project_id=? and s.step='REPORT' and s.run_id=?
                """,project,report).map(this::chain);
    }
    public List<Step> steps(UUID id) {
        return dsl.fetch("select * from source_baseline_chain_steps where chain_id=? order by step",id).map(row->
                new Step(row.get("step",String.class),row.get("task_id",UUID.class),row.get("run_id",UUID.class),row.get("version",Long.class),row.get("status",String.class)));
    }
    public void transition(Chain expected,State next,String reason) {
        if(dsl.execute("update source_baseline_analysis_chains set status=?,reason_code=?,version=version+1,updated_at=now() where project_id=? and id=? and version=?",
                next.name(),reason,expected.projectId(),expected.id(),expected.version())!=1)throw SourceWorkspace.conflict("SOURCE_CHAIN_CHANGED");
    }
    public void queued(Chain expected,String step,UUID task,UUID run,Map<String,Object> guard) {
        dsl.execute("""
                insert into source_baseline_chain_steps(chain_id,step,task_id,run_id,status) values(?,?,?,?,'QUEUED')
                on conflict(chain_id,step) do update set task_id=excluded.task_id,run_id=excluded.run_id,status='QUEUED',version=source_baseline_chain_steps.version+1
                where source_baseline_chain_steps.task_id is null or source_baseline_chain_steps.status in ('FAILED','CANCELLED')
                """,expected.id(),step,task,run);
        var row=steps(expected.id()).stream().filter(value->step.equals(value.step())).findFirst().orElseThrow();
        if(!task.equals(row.taskId()))throw SourceWorkspace.conflict("SOURCE_CHAIN_CHANGED");
        if(dsl.execute("""
                update source_baseline_analysis_chains set status=?,report_guard=?::jsonb,reason_code=null,version=version+1,updated_at=now()
                where project_id=? and id=? and version=?
                ""","KB".equals(step)?"KB_RUNNING":"REPORT_RUNNING",json(guard),expected.projectId(),expected.id(),expected.version())!=1)
            throw SourceWorkspace.conflict("SOURCE_CHAIN_CHANGED");
    }
    public void finishStep(UUID chain,String step,String status) {
        dsl.execute("update source_baseline_chain_steps set status=? where chain_id=? and step=?",status,chain,step);
    }
    private Chain chain(org.jooq.Record row) {
        return new Chain(row.get("id",UUID.class),row.get("project_id",UUID.class),row.get("confirmation_id",UUID.class),row.get("actor_id",UUID.class),
                row.get("version",Long.class),State.valueOf(row.get("status",String.class)),object(row.get("input_snapshot",JSONB.class)),object(row.get("report_guard",JSONB.class)),row.get("reason_code",String.class));
    }
    private Map<String,Object> object(JSONB value) {
        try {return mapper.readValue(value.data(),new TypeReference<LinkedHashMap<String,Object>>(){});}
        catch(java.io.IOException ex) {throw new IllegalStateException("SOURCE_CHAIN_INVALID",ex);}
    }
    private JSONB json(Object value) {
        try {return JSONB.valueOf(mapper.writeValueAsString(value));}
        catch(java.io.IOException ex) {throw new IllegalArgumentException("SOURCE_CHAIN_INVALID",ex);}
    }
}
