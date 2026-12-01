package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.testfixture.JooqMockDatabase;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class SourceOperationRepositoryTests {
    @Test void idempotencyIsScopedAndConflictingBodiesDoNotReuseReceipt() throws Exception {
        try(var db=new JooqMockDatabase()) {
            UUID project=UUID.randomUUID(),actor=UUID.randomUUID();var repo=new SourceOperationRepository(db.dsl(),new ObjectMapper());
            Field<?>[] fields={DSL.field("request_hash",String.class),DSL.field("response",JSONB.class)};
            db.enqueueResult(db.result(fields));assertThat(repo.replay(project,actor,"BEGIN","key","hash")).isNull();
            db.enqueueResult(db.result(fields,new Object[]{"hash",JSONB.valueOf("{\"id\":\"original\"}")}));
            assertThat(repo.replay(project,actor,"BEGIN","key","hash")).containsEntry("id","original");
            assertThat(db.lastExecution().bindings()).containsExactly(project,actor,"BEGIN","key");
            db.enqueueResult(db.result(fields,new Object[]{"other",JSONB.valueOf("{}")}));
            assertThatThrownBy(()->repo.replay(project,actor,"BEGIN","key","hash")).hasMessageContaining("不同请求");
            db.enqueueResult(db.result(fields,new Object[]{"hash",JSONB.valueOf("broken")}));
            assertThatThrownBy(()->repo.replay(project,actor,"BEGIN","key","hash")).hasMessage("SOURCE_OPERATION_RESPONSE_INVALID");
            db.enqueueRows(1);repo.remember(project,actor,"BEGIN","key","hash",Map.of("id","original"));
            assertThat(db.lastExecution().bindings()).containsExactly(project,actor,"BEGIN","key","hash","{\"id\":\"original\"}");
            for(String key:new String[]{null,""," ","x".repeat(201)})
                assertThatThrownBy(()->SourceOperationRepository.validateKey(key)).hasMessageContaining("Idempotency-Key");
            db.verifyComplete();
        }
    }
}
