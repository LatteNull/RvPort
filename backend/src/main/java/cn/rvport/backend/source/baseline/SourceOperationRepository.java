package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.error.ApiException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;

/** 项目锁内查询/登记，与对应业务事实同事务提交。 */
@Repository
public class SourceOperationRepository {
    private final DSLContext dsl;
    private final ObjectMapper mapper;
    public SourceOperationRepository(DSLContext dsl,ObjectMapper mapper) { this.dsl=dsl;this.mapper=mapper; }
    public Map<String,Object> replay(UUID project,UUID actor,String operation,String key,String hash) {
        validateKey(key);
        var row=dsl.fetchOptional("""
                select request_hash,response from source_operation_receipts
                where project_id=? and actor_id=? and operation=? and idempotency_key=?
                """,project,actor,operation,key).orElse(null);
        if(row==null)return null;
        if(!hash.equals(row.get("request_hash",String.class))) throw new ApiException(HttpStatus.CONFLICT,"SOURCE_IDEMPOTENCY_CONFLICT",
                "幂等键已经用于不同请求",Map.of("messageEn","The idempotency key was used for a different request"));
        try { return mapper.readValue(row.get("response",JSONB.class).data(),new TypeReference<Map<String,Object>>(){}); }
        catch(java.io.IOException ex) { throw new IllegalStateException("SOURCE_OPERATION_RESPONSE_INVALID",ex); }
    }
    public void remember(UUID project,UUID actor,String operation,String key,String hash,Map<String,Object> response) {
        validateKey(key);
        try {
            dsl.execute("""
                    insert into source_operation_receipts(project_id,actor_id,operation,idempotency_key,request_hash,response)
                    values(?,?,?,?,?,?::jsonb)
                    """,project,actor,operation,key,hash,mapper.writeValueAsString(response));
        } catch(com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalArgumentException("SOURCE_OPERATION_RESPONSE_INVALID",ex); }
    }
    public static void validateKey(String key) {
        if(key==null || key.isBlank() || key.length()>200) throw new ApiException(HttpStatus.BAD_REQUEST,"SOURCE_REQUEST_INVALID",
                "请提供有效的 Idempotency-Key",Map.of("messageEn","Provide a valid Idempotency-Key"));
    }
}
