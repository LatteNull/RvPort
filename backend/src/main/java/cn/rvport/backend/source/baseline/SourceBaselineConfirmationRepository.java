package cn.rvport.backend.source.baseline;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.springframework.stereotype.Repository;

/** 确认、自动链与第一步待投递记录必须在项目锁内同事务登记。 */
@Repository
public class SourceBaselineConfirmationRepository {
    private final DSLContext dsl;
    private final ObjectMapper mapper;
    public SourceBaselineConfirmationRepository(DSLContext dsl,ObjectMapper mapper) { this.dsl=dsl;this.mapper=mapper; }
    public Map<String,Object> replay(UUID project,UUID actor,String key,String hash) {
        var row=dsl.fetchOptional("select request_hash,response from source_baseline_confirmations where project_id=? and actor_id=? and idempotency_key=?",project,actor,key).orElse(null);
        if(row==null)return null;
        if(!hash.equals(row.get("request_hash",String.class)))throw SourceWorkspace.conflict("SOURCE_IDEMPOTENCY_CONFLICT");
        return object(row.get("response",JSONB.class));
    }
    public void create(UUID id,SourceWorkspace previous,UUID actor,String key,String hash,String mode,Map<String,Object> input,Map<String,Object> response) {
        dsl.execute("""
                insert into source_baseline_confirmations(id,project_id,actor_id,idempotency_key,request_hash,old_commit,new_commit,
                    old_revision_id,new_revision_id,generation,mode,input_snapshot,response)
                values(?,?,?,?,?,?,?,?,?,?,?,?::jsonb,?::jsonb)
                """,id,previous.projectId(),actor,key,hash,previous.baselineCommit(),previous.headCommit(),previous.baselineRevisionId(),previous.headRevisionId(),
                Math.addExact(previous.baselineGeneration(),1),mode,json(input),json(response));
    }
    public void createChain(UUID chain,UUID project,UUID confirmation,UUID actor,Map<String,Object> input,Map<String,Object> guard) {
        dsl.execute("""
                insert into source_baseline_analysis_chains(id,project_id,confirmation_id,actor_id,status,input_snapshot,report_guard)
                values(?,?,?,?,'PENDING_KB',?::jsonb,?::jsonb)
                """,chain,project,confirmation,actor,json(input),json(guard));
        dsl.execute("insert into source_baseline_chain_steps(chain_id,step,status) values(?,'KB','PENDING')",chain);
    }
    /** 不读取 manifest；生成序号还覆盖失败/在途生成，草稿与迁移投影分开比较。 */
    public Map<String,Object> reportGuard(UUID project) {
        var row=dsl.fetchOne("""
                select coalesce((select max(generation_sequence) from report_review_runs where project_id=?),0) as generation,
                    r.report_id,d.version as draft_version,d.migration_projection_version
                from (select 1) anchor left join report_review_runs r on r.project_id=? and r.publish_state='CURRENT'
                left join report_review_drafts d on d.report_id=r.report_id
                """,project,project);
        var result=new LinkedHashMap<String,Object>();result.put("generationSequence",row.get("generation",Long.class));
        result.put("reportId",row.get("report_id",UUID.class));result.put("draftVersion",row.get("draft_version",Long.class));
        result.put("migrationProjectionVersion",row.get("migration_projection_version",Long.class));return result;
    }
    private JSONB json(Object value) {
        try {return JSONB.valueOf(mapper.writeValueAsString(value));}
        catch(java.io.IOException ex) {throw new IllegalArgumentException("SOURCE_CONFIRMATION_INVALID",ex);}
    }
    private Map<String,Object> object(JSONB value) {
        try {return mapper.readValue(value.data(),new TypeReference<Map<String,Object>>(){});}
        catch(java.io.IOException ex) {throw new IllegalStateException("SOURCE_CONFIRMATION_INVALID",ex);}
    }
}
