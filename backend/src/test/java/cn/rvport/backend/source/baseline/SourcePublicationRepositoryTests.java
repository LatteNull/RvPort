package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import cn.rvport.backend.testfixture.JooqMockDatabase;
import java.util.*;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class SourcePublicationRepositoryTests {
    final UUID project=UUID.randomUUID(),session=UUID.randomUUID(),id=UUID.randomUUID();
    final JSONB prepared=JSONB.valueOf("{\"commit\":\"abc\"}"),response=JSONB.valueOf("{\"status\":\"PUBLISHED\"}");
    SourcePublicationRepository.Operation operation() { return new SourcePublicationRepository.Operation(id,project,session,"key","hash",
            SourcePublicationRepository.State.PREPARING,prepared,null,null); }
    @Test void scopedReadsMapDurablePublicationAndRecoveryState() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourcePublicationRepository(db.dsl());
            db.enqueueResult(db.result(fields(),values()));
            assertThat(repo.find(project,session,"key")).contains(operation());
            assertThat(db.lastExecution().bindings()).containsExactly(project,session,"key");
            db.enqueueResult(db.result(fields(),values()));assertThat(repo.find(project,id)).contains(operation());
            assertThat(db.lastExecution().bindings()).containsExactly(project,id);
            db.enqueueResult(db.result(fields()));assertThat(repo.find(project,id)).isEmpty();
            db.enqueueResult(db.result(fields(),values()));assertThat(repo.recoverable(100)).containsExactly(operation());
            assertThat(db.lastExecution().normalizedSql()).contains("'PREPARING','REGISTERED','RECOVERY_REQUIRED'");
            for(int limit:new int[]{0,101})assertThatThrownBy(()->repo.recoverable(limit)).hasMessage("SOURCE_RECOVERY_LIMIT_INVALID");
            db.verifyComplete();
        }
    }
    @Test void preparationAndStateTransitionAreFencedAndNeverReplaceStoredResponseWithNull() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourcePublicationRepository(db.dsl());var operation=operation();
            db.enqueueRows(1);repo.begin(operation);assertThat(db.lastExecution().bindings()).contains(project,session,"key","hash");
            db.enqueueRows(1);assertThat(repo.prepared(operation,prepared)).isTrue();
            assertThat(db.lastExecution().bindings()).contains(project,id,"hash");
            db.enqueueRows(0);assertThat(repo.prepared(operation,prepared)).isFalse();
            db.enqueueRows(1);assertThat(repo.transition(operation,SourcePublicationRepository.State.REGISTERED,response,null)).isTrue();
            assertThat(db.lastExecution().normalizedSql()).contains("response=coalesce(?::jsonb,response)","state=? and request_hash=?");
            db.enqueueRows(0);assertThat(repo.transition(operation,SourcePublicationRepository.State.ABORTED,null,"failed")).isFalse();
            assertThatThrownBy(()->repo.begin(new SourcePublicationRepository.Operation(id,project,session,"key","hash",SourcePublicationRepository.State.COMPLETED,prepared,response,null)))
                    .hasMessage("SOURCE_PUBLICATION_STATE_INVALID");
            assertThatThrownBy(()->repo.begin(new SourcePublicationRepository.Operation(id,project,session,"key","hash",SourcePublicationRepository.State.PREPARING,prepared,response,null)))
                    .hasMessage("SOURCE_PUBLICATION_STATE_INVALID");
            db.verifyComplete();
        }
    }
    Field<?>[] fields() {return new Field<?>[]{DSL.field("id",UUID.class),DSL.field("project_id",UUID.class),DSL.field("session_id",UUID.class),
            DSL.field("operation_key",String.class),DSL.field("request_hash",String.class),DSL.field("state",String.class),DSL.field("prepared",JSONB.class),
            DSL.field("response",JSONB.class),DSL.field("reason_code",String.class)};}
    Object[] values() {return new Object[]{id,project,session,"key","hash","PREPARING",prepared,null,null};}
}
