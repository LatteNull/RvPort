package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import cn.rvport.backend.testfixture.JooqMockDatabase;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class SourceBaselineConfirmationRepositoryTests {
    @Test void confirmationReceiptIsScopedAndPayloadConflictIsNotReplayed() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourceBaselineConfirmationRepository(db.dsl(),new ObjectMapper());UUID project=UUID.randomUUID(),actor=UUID.randomUUID();
            Field<?>[] fields={DSL.field("request_hash",String.class),DSL.field("response",JSONB.class)};
            db.enqueueResult(db.result(fields));assertThat(repo.replay(project,actor,"key","hash")).isNull();
            db.enqueueResult(db.result(fields,new Object[]{"hash",JSONB.valueOf("{\"baselineCommit\":\"fixed\"}")}));
            assertThat(repo.replay(project,actor,"key","hash")).containsEntry("baselineCommit","fixed");
            assertThat(db.lastExecution().bindings()).containsExactly(project,actor,"key");
            db.enqueueResult(db.result(fields,new Object[]{"changed",JSONB.valueOf("{}")}));
            assertThatThrownBy(()->repo.replay(project,actor,"key","hash")).hasMessageContaining("变化");
            db.enqueueResult(db.result(fields,new Object[]{"hash",JSONB.valueOf("invalid")}));
            assertThatThrownBy(()->repo.replay(project,actor,"key","hash")).hasMessage("SOURCE_CONFIRMATION_INVALID");db.verifyComplete();
        }
    }
    @Test void confirmationAndChainPersistFixedIdentityAndOnlyLightweightReportGuard() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourceBaselineConfirmationRepository(db.dsl(),new ObjectMapper());UUID project=UUID.randomUUID(),actor=UUID.randomUUID(),id=UUID.randomUUID();
            var workspace=new SourceWorkspace(project,"GIT","a".repeat(40),"a".repeat(40),"b".repeat(40),UUID.randomUUID(),UUID.randomUUID(),
                    SourceWorkspace.State.BASELINE_PENDING,4,2,1,"private");
            db.enqueueRows(1);repo.create(id,workspace,actor,"key","hash","KB_STANDARD",Map.of("actor",actor),Map.of("state","READY"));
            assertThat(db.lastExecution().bindings()).contains(id,project,actor,"key","hash",workspace.headCommit(),3L,"KB_STANDARD");
            db.enqueueRows(1);db.enqueueRows(1);repo.createChain(id,project,UUID.randomUUID(),actor,Map.of(),Map.of());
            assertThat(db.lastExecution().normalizedSql()).contains("source_baseline_chain_steps","'PENDING'");
            Field<?>[] fields={DSL.field("generation",Long.class),DSL.field("report_id",UUID.class),DSL.field("draft_version",Long.class),DSL.field("migration_projection_version",Long.class)};
            db.enqueueResult(db.result(fields,new Object[]{3L,id,4L,2L}));
            assertThat(repo.reportGuard(project)).containsEntry("generationSequence",3L).containsEntry("draftVersion",4L).containsEntry("migrationProjectionVersion",2L);
            assertThat(db.lastExecution().normalizedSql()).doesNotContain("manifest");db.verifyComplete();
        }
    }
}
