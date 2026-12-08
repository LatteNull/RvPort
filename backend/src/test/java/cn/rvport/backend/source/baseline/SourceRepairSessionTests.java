package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static cn.rvport.backend.source.baseline.SourceWorkspaceTests.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SourceRepairSessionTests {
    private final OffsetDateTime now=OffsetDateTime.parse("2026-11-30T10:00:00Z");
    private final UUID id=UUID.randomUUID(),actor=UUID.randomUUID(),task=UUID.randomUUID(),attempt=UUID.randomUUID();
    private SourceRepairSession session(SourceRepairSession.Status status,OffsetDateTime expires) {
        return new SourceRepairSession(id,PROJECT,actor,task,attempt,SourceRepairSession.Kind.AI_REPAIR,A,3,2,status,expires,"private/candidate");
    }
    @Test void taskAndManualOwnershipAreBoundToProjectActorAndAttempt() {
        var value=session(SourceRepairSession.Status.ACTIVE,now.plusMinutes(5));
        value.requireOwner(PROJECT,actor,task,attempt);
        for(int i=0;i<4;i++) {
            UUID[] identity={PROJECT,actor,task,attempt};identity[i]=UUID.randomUUID();
            assertThatThrownBy(()->value.requireOwner(identity[0],identity[1],identity[2],identity[3])).hasMessageContaining("失效");
        }
        var manual=new SourceRepairSession(id,PROJECT,actor,null,null,SourceRepairSession.Kind.MANUAL_REPAIR,A,3,2,
                SourceRepairSession.Status.ACTIVE,now.plusMinutes(5),"private");
        manual.requireOwner(PROJECT,actor,null,null);
    }
    @Test void activeLeaseRequiresExactWorkspaceAndStrictlyFutureExpiry() {
        var value=session(SourceRepairSession.Status.ACTIVE,now.plusMinutes(5));
        value.requireActive(workspace(SourceWorkspace.State.EDITING,false),now);
        for(var status:SourceRepairSession.Status.values()) {
            if(status!=SourceRepairSession.Status.ACTIVE)
                assertThatThrownBy(()->session(status,now.plusMinutes(5)).requireActive(workspace(SourceWorkspace.State.EDITING,false),now));
        }
        for(var expires:new OffsetDateTime[]{now,now.minusSeconds(1)})
            assertThatThrownBy(()->session(SourceRepairSession.Status.ACTIVE,expires).requireActive(workspace(SourceWorkspace.State.EDITING,false),now));
        for(var bad:new SourceWorkspace[]{workspace(SourceWorkspace.State.READY,false),workspace(SourceWorkspace.State.EDITING,true),
                new SourceWorkspace(UUID.randomUUID(),"ARCHIVE",A,A,A,BASE,BASE,SourceWorkspace.State.EDITING,3,1,2,"p"),
                new SourceWorkspace(PROJECT,"ARCHIVE",A,A,A,BASE,BASE,SourceWorkspace.State.EDITING,4,1,2,"p"),
                new SourceWorkspace(PROJECT,"ARCHIVE",A,A,A,BASE,BASE,SourceWorkspace.State.EDITING,3,1,3,"p")})
            assertThatThrownBy(()->value.requireActive(bad,now));
    }
    @Test void malformedPersistentIdentityIsRejected() {
        for(long[] number:new long[][]{{0,1},{1,0}})
            assertThatThrownBy(()->new SourceRepairSession(id,PROJECT,actor,null,null,SourceRepairSession.Kind.IMPORT,A,number[0],number[1],
                    SourceRepairSession.Status.ACTIVE,now,"p")).hasMessage("SOURCE_SESSION_INVALID");
        for(UUID[] pair:new UUID[][]{{task,null},{null,attempt},{null,null}})
            assertThatThrownBy(()->new SourceRepairSession(id,PROJECT,actor,pair[0],pair[1],SourceRepairSession.Kind.AI_REPAIR,A,1,1,
                    SourceRepairSession.Status.ACTIVE,now,"p")).hasMessage("SOURCE_SESSION_INVALID");
    }
    @Test void verifyRepairRequiresTaskAndAllowsAttemptlessApiClaim() {
        // VERIFY_REPAIR：task 溯源必填；发布由 API 触发，attempt 为空合法（0145 CHECK 同形态）
        var value=new SourceRepairSession(id,PROJECT,actor,task,null,SourceRepairSession.Kind.VERIFY_REPAIR,A,1,1,
                SourceRepairSession.Status.ACTIVE,now,"p");
        value.requireOwner(PROJECT,actor,task,null);
        assertThatThrownBy(()->new SourceRepairSession(id,PROJECT,actor,null,null,SourceRepairSession.Kind.VERIFY_REPAIR,A,1,1,
                SourceRepairSession.Status.ACTIVE,now,"p")).hasMessage("SOURCE_SESSION_INVALID");
    }
}
