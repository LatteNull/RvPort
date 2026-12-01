package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static cn.rvport.backend.source.baseline.SourceWorkspaceTests.*;
import cn.rvport.backend.testfixture.JooqMockDatabase;
import java.util.*;
import org.jooq.Field;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;

class SourceWorkspaceRepositoryTests {
    @Test void currentChainIsRestrictedToCurrentConfirmationAndExcludesConfiguration()throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourceWorkspaceRepository(db.dsl());var chain=Map.<String,Object>of("chainId",UUID.randomUUID(),"status","KB_RUNNING","version",2L);
            enqueue(db,chain);assertThat(repo.currentChain(PROJECT)).contains(chain);
            assertThat(db.lastExecution().bindings()).containsExactly(PROJECT);
            assertThat(db.lastExecution().normalizedSql()).contains("w.baseline_generation=b.generation","b.project_id=c.project_id")
                    .doesNotContain("input_snapshot","report_guard");
            db.enqueueResult(db.result(new Field<?>[]{DSL.field("chainId",UUID.class)}));
            assertThat(repo.currentChain(PROJECT)).isEmpty();db.verifyComplete();
        }
    }
    @Test void validationQuerySeparatesLegacyInitialAndConfirmedRevisionsFromCandidates()throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourceWorkspaceRepository(db.dsl());
            for(boolean accepted:List.of(true,false)) {
                db.enqueueResult(db.result(new Field<?>[]{DSL.field("exists",Boolean.class)},new Object[]{accepted}));
                assertThat(repo.confirmedForValidation(PROJECT,BASE)).isEqualTo(accepted);
                assertThat(db.lastExecution().bindings()).containsExactly(PROJECT,BASE);
                assertThat(db.lastExecution().normalizedSql()).contains("source_revisions","not exists","w.initial_commit","b.new_revision_id=r.id");
            }
            db.verifyComplete();
        }
    }
    @Test void initializationAndReadsBindProjectAndImmutableCommitIdentity() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourceWorkspaceRepository(db.dsl()); var ready=workspace(SourceWorkspace.State.READY,false);
            db.enqueueRows(1).enqueueRows(1); repo.lockProject(PROJECT);
            assertThat(db.executions().getFirst().sql()).contains("rvport-kb-context");
            assertThat(db.lastExecution().bindings()).containsExactly(PROJECT);
            db.enqueueRows(1).enqueueRows(1); repo.initialize(ready,A,PROJECT,"初始基线","Initial baseline");
            assertThat(db.lastExecution().bindings()).containsExactly(PROJECT,A,null,A,BASE,"IMPORT",PROJECT,null,"初始基线","Initial baseline",PROJECT);
            var row=new LinkedHashMap<String,Object>();
            row.put("project_id",PROJECT);row.put("origin_type","ARCHIVE");row.put("initial_commit",A);row.put("baseline_commit",A);
            row.put("head_commit",A);row.put("baseline_revision_id",BASE);row.put("head_revision_id",BASE);row.put("state","READY");
            row.put("version",3L);row.put("baseline_generation",1L);row.put("lease_generation",2L);row.put("repository_path","private/repo");
            enqueue(db,row);assertThat(repo.find(PROJECT)).contains(ready);
            assertThat(db.lastExecution().bindings()).containsExactly(PROJECT);
            db.enqueueResult(db.result(new Field<?>[]{DSL.field("project_id",UUID.class)}));assertThat(repo.find(PROJECT)).isEmpty();
            db.verifyComplete();
        }
    }

    @Test void commitQueriesHaveFixedCursorAndProjectScope() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourceWorkspaceRepository(db.dsl());
            var row=new LinkedHashMap<String,Object>();
            row.put("commit_sha",B);row.put("parent_commit",A);row.put("tree_sha",A);row.put("revision_id",HEAD);
            row.put("sequence",2L);row.put("origin","AI_REPAIR");row.put("actor_id",PROJECT);row.put("task_id",null);
            row.put("summary","修复");row.put("summary_en","Repair");
            var created=java.time.OffsetDateTime.parse("2026-11-30T10:00:00Z");row.put("created_at",created);
            var expected=new SourceWorkspaceRepository.Commit(B,A,A,HEAD,2,"AI_REPAIR",PROJECT,null,"修复","Repair",created);
            enqueue(db,row);assertThat(repo.commit(PROJECT,B)).contains(expected);
            assertThat(db.lastExecution().bindings()).containsExactly(PROJECT,B);
            enqueue(db,row);assertThat(repo.revision(PROJECT,HEAD)).contains(expected);
            assertThat(db.lastExecution().bindings()).containsExactly(PROJECT,HEAD);
            enqueue(db,row);assertThat(repo.commits(PROJECT,2,3,20)).containsExactly(expected);
            assertThat(db.lastExecution().bindings()).containsExactly(PROJECT,2L,3L,20);
            assertThat(db.lastExecution().sql()).contains("sequence<=?","sequence<?","order by sequence desc");
            enqueue(db,Map.of("total",2L));assertThat(repo.pendingCount(workspace(SourceWorkspace.State.BASELINE_PENDING,true))).isEqualTo(2);
            assertThat(db.lastExecution().bindings()).containsExactly(PROJECT,PROJECT,A);
            for(long[] args:new long[][]{{0,1,1},{1,0,1},{1,1,0},{1,1,101}})
                assertThatThrownBy(()->repo.commits(PROJECT,args[0],args[1],(int)args[2])).hasMessage("SOURCE_PAGE_INVALID");
            db.verifyComplete();
        }
    }

    @Test void compareAndSwapGuardsPreventLostWrites() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourceWorkspaceRepository(db.dsl());var editing=workspace(SourceWorkspace.State.EDITING,false);
            for(int affected:new int[]{1,0}) {
                db.enqueueRows(affected);assertThat(repo.acquireLease(editing)).isEqualTo(affected==1);
                assertThat(db.lastExecution().bindings()).containsExactly(PROJECT,3L,A);
                assertThat(db.lastExecution().sql()).contains("lease_generation=lease_generation+1","state in ('READY','BASELINE_PENDING')");
                db.enqueueRows(affected);assertThat(repo.releaseLease(editing)).isEqualTo(affected==1);
                assertThat(db.lastExecution().bindings()).containsExactly(PROJECT,3L,2L);
                db.enqueueRows(affected);assertThat(repo.changeState(editing,SourceWorkspace.State.RECOVERY_REQUIRED)).isEqualTo(affected==1);
                assertThat(db.lastExecution().bindings()).containsExactly("RECOVERY_REQUIRED",PROJECT,3L,A,"EDITING");
                db.enqueueRows(affected);assertThat(repo.advanceHead(editing,B,HEAD,2)).isEqualTo(affected==1);
                assertThat(db.lastExecution().bindings()).containsExactly(B,HEAD,B,PROJECT,A,3L,2L);
                assertThat(db.lastExecution().sql()).contains("lease_generation=?","state='EDITING'");
                db.enqueueRows(affected);assertThat(repo.confirm(workspace(SourceWorkspace.State.BASELINE_PENDING,true))).isEqualTo(affected==1);
                assertThat(db.lastExecution().bindings()).containsExactly(PROJECT,B,A,3L);
                assertThat(db.lastExecution().sql()).contains("baseline_generation=baseline_generation+1","state='BASELINE_PENDING'");
            }
            db.enqueueRows(1);repo.recordCommit(PROJECT,B,A,A,HEAD,"AI_REPAIR",PROJECT,PROJECT,"修复","Repair");
            assertThat(db.lastExecution().bindings()).containsExactly(PROJECT,B,A,A,HEAD,"AI_REPAIR",PROJECT,PROJECT,"修复","Repair",PROJECT);
            db.verifyComplete();
        }
    }

    @Test void invalidInitializationDoesNotWrite() throws Exception {
        try(var db=new JooqMockDatabase()) {
            var repo=new SourceWorkspaceRepository(db.dsl());
            assertThatThrownBy(()->repo.initialize(workspace(SourceWorkspace.State.EDITING,false),A,PROJECT,"x","x"))
                    .hasMessage("SOURCE_INITIAL_BASELINE_INVALID");
            assertThatThrownBy(()->repo.initialize(new SourceWorkspace(PROJECT,"GIT",A,B,B,BASE,BASE,SourceWorkspace.State.READY,1,1,0,"p"),A,PROJECT,"x","x"))
                    .hasMessage("SOURCE_INITIAL_BASELINE_INVALID");
            assertThatThrownBy(()->repo.initialize(new SourceWorkspace(PROJECT,"GIT",A,A,A,BASE,HEAD,SourceWorkspace.State.READY,1,1,0,"p"),A,PROJECT,"x","x"))
                    .hasMessage("SOURCE_INITIAL_BASELINE_INVALID");
            assertThat(db.executions()).isEmpty();
        }
    }

    @SuppressWarnings({"rawtypes","unchecked"})
    private static void enqueue(JooqMockDatabase db,Map<String,Object> values) {
        Field<?>[] fields=values.entrySet().stream().map(e->DSL.field(DSL.name(e.getKey()),(Class)(e.getValue()==null?UUID.class:e.getValue().getClass()))).toArray(Field<?>[]::new);
        db.enqueueResult(db.result(fields,values.values().toArray()));
    }
}
