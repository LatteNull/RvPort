package cn.rvport.backend.report.review;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.springframework.stereotype.Repository;

@Repository
public class ReportAiCheckpointRepository {
    private final DSLContext dsl;
    private final ObjectMapper mapper;
    public ReportAiCheckpointRepository(DSLContext dsl, ObjectMapper mapper) { this.dsl = dsl; this.mapper = mapper; }

    public Optional<List<AiReviewValidator.Result>> find(UUID task, String plan, String config, int batch) {
        return dsl.fetchOptional("select results from report_ai_review_checkpoints where task_id=? and plan_digest=? and configuration_digest=? and batch_index=?",
                task, plan, config, batch).map(row -> {
            try { return mapper.readValue(row.get("results", JSONB.class).data(),
                    mapper.getTypeFactory().constructCollectionType(List.class, AiReviewValidator.Result.class)); }
            catch (java.io.IOException ex) { throw new IllegalStateException("REPORT_AI_CHECKPOINT_INVALID", ex); }
        });
    }

    public void save(UUID task, String plan, String config, int batch, List<AiReviewValidator.Result> results) {
        String json;
        try { json = mapper.writeValueAsString(results); }
        catch (java.io.IOException ex) { throw new IllegalStateException("REPORT_AI_CHECKPOINT_INVALID", ex); }
        int changed = dsl.execute("""
                insert into report_ai_review_checkpoints(task_id,plan_digest,configuration_digest,batch_index,results)
                values(?,?,?,?,?::jsonb) on conflict(task_id,plan_digest,configuration_digest,batch_index) do nothing
                """, task, plan, config, batch, json);
        if (changed == 0 && !find(task, plan, config, batch).orElseThrow().equals(results))
            throw new IllegalStateException("REPORT_AI_CHECKPOINT_CONFLICT");
    }

    public record Reservation(UUID id,long seconds) { }
    public long remaining(UUID task,long maximum) {
        var row=dsl.fetchOne("select charged_seconds from report_ai_execution_budgets where task_id=?",task);
        return Math.max(0,maximum-(row==null?0:row.get("charged_seconds",Long.class)));
    }
    /** 在 context.publish 的短事务内预占上限；崩溃时保留预占量，避免无限重试重置。 */
    public Reservation reserve(UUID task,UUID attempt,long requested,long maximum) {
        if(attempt==null || requested<1 || maximum<1 || maximum>7200)throw new IllegalArgumentException("REPORT_AI_BUDGET_INVALID");
        dsl.execute("insert into report_ai_execution_budgets(task_id) values(?) on conflict do nothing",task);
        long charged=dsl.fetchOne("select charged_seconds from report_ai_execution_budgets where task_id=? for update",task)
                .get("charged_seconds",Long.class);
        long seconds=Math.min(requested,Math.max(0,maximum-charged));
        if(seconds==0)return new Reservation(null,0);
        UUID id=UUID.randomUUID();
        dsl.execute("update report_ai_execution_budgets set charged_seconds=charged_seconds+? where task_id=?",seconds,task);
        dsl.execute("insert into report_ai_execution_reservations(id,task_id,attempt_id,reserved_seconds) values(?,?,?,?)",id,task,attempt,seconds);
        return new Reservation(id,seconds);
    }
    public void settle(UUID task,UUID attempt,Reservation reservation,long elapsedSeconds) {
        if(elapsedSeconds<0)throw new IllegalArgumentException("REPORT_AI_BUDGET_INVALID");
        // 原子结算且只能由当前 attempt 释放未使用部分。迟到结算不回退已登记预算。
        dsl.execute("""
                with settled as (
                  update report_ai_execution_reservations set settled=true
                  where id=? and task_id=? and attempt_id=? and not settled and reserved_seconds=?
                  returning reserved_seconds)
                update report_ai_execution_budgets set charged_seconds=charged_seconds-
                  (select greatest(0,reserved_seconds-?) from settled)
                where task_id=? and exists(select 1 from settled)
                """,reservation.id(),task,attempt,reservation.seconds(),elapsedSeconds,task);
    }
}
