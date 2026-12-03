package cn.rvport.backend.report.review;

import static org.assertj.core.api.Assertions.*;
import cn.rvport.backend.testfixture.JooqMockDatabase;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.jooq.JSONB;
import org.junit.jupiter.api.Test;

class ReportAiCheckpointRepositoryTests {
    @Test void remainingBudgetUsesDurableChargesAndCannotBecomeNegative() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new ReportAiCheckpointRepository(db.dsl(),new ObjectMapper());var task=UUID.randomUUID();
            ReviewWorkspaceRepositoryTests.enqueue(db,Map.of("charged_seconds",30L));
            assertThat(repo.remaining(task,40)).isEqualTo(10);
            assertThat(db.lastExecution().bindings()).containsExactly(task);
            ReviewWorkspaceRepositoryTests.enqueue(db,Map.of("charged_seconds",50L));
            assertThat(repo.remaining(task,40)).isZero();
            db.enqueueResult(db.result(new org.jooq.Field<?>[]{org.jooq.impl.DSL.field("charged_seconds",Long.class)}));
            assertThat(repo.remaining(task,40)).isEqualTo(40);db.verifyComplete();
        }
    }
    @Test void budgetsPersistAcrossAttemptsAndSettleExactlyOnce() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repository=new ReportAiCheckpointRepository(db.dsl(),new ObjectMapper());UUID task=UUID.randomUUID(),attempt=UUID.randomUUID();
            db.enqueueRows(1);ReviewWorkspaceRepositoryTests.enqueue(db,Map.of("charged_seconds",7190L));db.enqueueRows(1);db.enqueueRows(1);
            var reservation=repository.reserve(task,attempt,30,7200);
            assertThat(reservation.seconds()).isEqualTo(10);assertThat(db.lastExecution().bindings()).containsExactly(reservation.id(),task,attempt,10L);
            db.enqueueRows(1);repository.settle(task,attempt,reservation,3);
            assertThat(db.lastExecution().sql()).contains("not settled","attempt_id=?","greatest(0,reserved_seconds-?)");
            assertThat(db.lastExecution().bindings()).containsExactly(reservation.id(),task,attempt,10L,3L,task);
            db.enqueueRows(0);ReviewWorkspaceRepositoryTests.enqueue(db,Map.of("charged_seconds",7200L));
            assertThat(repository.reserve(task,UUID.randomUUID(),30,7200).seconds()).isZero();
            assertThatThrownBy(()->repository.reserve(task,null,30,7200)).hasMessage("REPORT_AI_BUDGET_INVALID");
            assertThatThrownBy(()->repository.reserve(task,attempt,0,7200)).hasMessage("REPORT_AI_BUDGET_INVALID");
            assertThatThrownBy(()->repository.reserve(task,attempt,30,0)).hasMessage("REPORT_AI_BUDGET_INVALID");
            assertThatThrownBy(()->repository.reserve(task,attempt,30,7201)).hasMessage("REPORT_AI_BUDGET_INVALID");
            assertThatThrownBy(()->repository.settle(task,attempt,reservation,-1)).hasMessage("REPORT_AI_BUDGET_INVALID");db.verifyComplete();
        }
    }
    @Test void bindsExactIdentityAndNeverOverwritesDifferentValidatedResults() throws Exception {
        try (var db = new JooqMockDatabase()) {
            var mapper = new ObjectMapper(); var repo = new ReportAiCheckpointRepository(db.dsl(), mapper);
            UUID task = UUID.randomUUID();
            var results = List.of(new AiReviewValidator.Result(UUID.randomUUID(),AiReviewValidator.Verdict.INSUFFICIENT_EVIDENCE,
                    "不足","Insufficient",null,null,List.of()));
            db.enqueueRows(1); repo.save(task,"plan","config",0,results);
            assertThat(db.lastExecution().sql()).contains("on conflict", "do nothing");
            assertThat(db.lastExecution().bindings()).containsExactly(task,"plan","config",0,mapper.writeValueAsString(results));
            db.enqueueRows(0);
            ReviewWorkspaceRepositoryTests.enqueue(db,Map.of("results",JSONB.valueOf(mapper.writeValueAsString(results))));
            repo.save(task,"plan","config",0,results);
            db.enqueueRows(0);
            ReviewWorkspaceRepositoryTests.enqueue(db,Map.of("results",JSONB.valueOf("[]")));
            assertThatThrownBy(()->repo.save(task,"plan","config",0,results)).hasMessage("REPORT_AI_CHECKPOINT_CONFLICT");
            ReviewWorkspaceRepositoryTests.enqueue(db,Map.of("results",JSONB.valueOf("{broken")));
            assertThatThrownBy(()->repo.find(task,"plan","config",0)).hasMessage("REPORT_AI_CHECKPOINT_INVALID");
            db.enqueueResult(db.result(new org.jooq.Field<?>[]{org.jooq.impl.DSL.field("results",JSONB.class)}));
            assertThat(repo.find(task,"other-plan","other-config",1)).isEmpty();
            db.verifyComplete();
        }
    }
}
