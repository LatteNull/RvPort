package cn.rvport.backend.database;

import static org.assertj.core.api.Assertions.*;
import cn.rvport.backend.ai.migration.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.DriverManager;
import java.util.*;
import org.jooq.impl.DSL;
import org.jooq.SQLDialect;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** 在独立 Compose 的真实 HTTP 夹具上验证查询谓词；所有数据修改在 finally 回滚。 */
@EnabledIfEnvironmentVariable(named="RVPORT_SOURCE_WORKFLOW_DB_TEST",matches="true")
class SourceWorkflowQueryDatabaseTests {
    @Test void frozenIdentityAndOwnLeaseAreCheckedByPostgres() throws Exception {
        assertThat(System.getenv("RVPORT_ACCEPTANCE_PROJECT")).isEqualTo("rvport-source-workflow-acceptance");
        try(var connection=DriverManager.getConnection(System.getenv("RVPORT_MIGRATION_TEST_JDBC_URL"),
                System.getenv("RVPORT_MIGRATION_TEST_USERNAME"),System.getenv("RVPORT_MIGRATION_TEST_PASSWORD"))) {
            connection.setAutoCommit(false);
            try {
                var db=DSL.using(connection,SQLDialect.POSTGRES);var mapper=new ObjectMapper();
                UUID project=UUID.fromString(System.getenv("RVPORT_SOURCE_WORKFLOW_PROJECT"));
                var workspace=db.fetchOne("select * from source_workspaces where project_id=?",project);
                assertThat(workspace.get("state",String.class)).isEqualTo("READY");
                UUID source=workspace.get("baseline_revision_id",UUID.class),actor=db.fetchOne("select created_by from projects where id=?",project).get(0,UUID.class);
                var row=db.fetchOne("select r.report_id,r.context_hash,d.review_revision,d.migration_projection_version from report_review_runs r join report_review_drafts d using(report_id) where r.project_id=? and r.publish_state='CURRENT'",project);
                var report=new AiMigrationReportSource.CurrentReport(row.get("report_id",UUID.class),row.get("context_hash",String.class),1,
                        row.get("review_revision",Long.class),row.get("migration_projection_version",Long.class));
                UUID task=UUID.randomUUID(),run=UUID.randomUUID();
                var identity=Map.of("projectId",project.toString(),"sourceRevisionId",source.toString(),
                        "baselineCommit",workspace.get("baseline_commit"),"headCommit",workspace.get("head_commit"),"baselineGeneration",workspace.get("baseline_generation"));
                var input=new LinkedHashMap<String,Object>();input.put("sourceBaseline",identity);input.put("sourceRevisionId",source);input.put("migrationRunId",run);
                input.put("reportId",report.reportId());input.put("reportContextHash",report.contextHash());
                input.put("executionContext",Map.of("reportReviewRevision",report.reviewRevision(),"reportMigrationProjectionVersion",report.migrationProjectionVersion()));
                String frozen=mapper.writeValueAsString(input);
                db.execute("insert into tasks(id,project_id,type,status,input_snapshot,created_by) values(?,?,'AI_MIGRATION','SUCCEEDED',?::jsonb,?)",task,project,frozen,actor);
                db.execute("""
                        insert into ai_migration_runs(id,project_id,task_id,scan_run_id,status,model_profile_id,agent_runtime_id,source_revision_id,report_id,report_context_hash)
                        values(?,?,?,(select id from kb_scan_runs where project_id=? order by finished_at desc nulls last,id desc limit 1),'SUCCEEDED',
                          (select id from model_profiles where owner_user_id=? limit 1),(select id from agent_runtimes where agent_type='CODEX' limit 1),?,?,?)
                        """,run,project,task,project,actor,source,report.reportId(),report.contextHash());
                var repository=new AiMigrationWorkflowRepository(db);
                assertThat(repository.current(project,report)).contains("SUCCEEDED");
                for(String status:List.of("PENDING","QUEUED","RUNNING")) {
                    db.execute("update tasks set status=? where id=?",status,task);
                    assertThat(repository.current(project,report)).contains(status);
                }
                db.execute("update tasks set status='SUCCEEDED' where id=?",task);
                assertThat(repository.current(UUID.randomUUID(),report)).isEmpty();
                assertThat(repository.latestIdentityKnown(project)).contains(true);
                UUID newerTask=UUID.randomUUID(),newerRun=UUID.randomUUID();
                db.execute("""
                        insert into tasks(id,project_id,type,status,input_snapshot,created_by)
                        select ?,project_id,type,'FAILED',jsonb_set(input_snapshot,'{migrationRunId}',to_jsonb(?::text)),created_by
                        from tasks where id=?
                        """,newerTask,newerRun.toString(),task);
                db.execute("""
                        insert into ai_migration_runs(id,project_id,task_id,scan_run_id,status,model_profile_id,agent_runtime_id,
                            source_revision_id,report_id,report_context_hash,created_at)
                        select ?,project_id,?,scan_run_id,'FAILED',model_profile_id,agent_runtime_id,
                            source_revision_id,report_id,report_context_hash,now()+interval '1 second'
                        from ai_migration_runs where id=?
                        """,newerRun,newerTask,run);
                assertThat(repository.current(project,report)).contains("FAILED");
                db.execute("update tasks set input_snapshot=jsonb_set(input_snapshot,'{sourceBaseline,headCommit}','\"other-head\"') where id=?",newerTask);
                assertThat(repository.current(project,report)).contains("SUCCEEDED");
                db.execute("delete from ai_migration_runs where id=?",newerRun);
                db.execute("delete from tasks where id=?",newerTask);
                for(String path:List.of("sourceBaseline,projectId","sourceBaseline,sourceRevisionId","sourceBaseline,baselineCommit",
                        "sourceBaseline,headCommit","sourceBaseline,baselineGeneration","sourceRevisionId","migrationRunId","reportId",
                        "reportContextHash","executionContext,reportReviewRevision","executionContext,reportMigrationProjectionVersion")) {
                    db.execute("update tasks set input_snapshot=jsonb_set(?::jsonb,?::text[],'\"different\"') where id=?",frozen,"{"+path+"}",task);
                    assertThat(repository.current(project,report)).as(path).isEmpty();
                    db.execute("update tasks set input_snapshot=?::jsonb #- ?::text[] where id=?",frozen,"{"+path+"}",task);
                    assertThat(repository.latestIdentityKnown(project)).as("missing "+path).contains(false);
                }
                db.execute("update tasks set input_snapshot=?::jsonb,status='RUNNING' where id=?",frozen,task);
                db.execute("update source_workspaces set state='EDITING',lease_generation=lease_generation+1 where project_id=?",project);
                UUID attempt=UUID.randomUUID(),session=UUID.randomUUID();
                db.execute("insert into task_runtime_handles(id,task_id,project_id,worker_instance_id,handle_type,status) values(?,?,?,'isolated-workflow','TASK','ACTIVE')",attempt,task,project);
                db.execute("""
                        insert into source_repair_sessions(id,project_id,actor_id,task_id,attempt_id,kind,expected_head,expected_version,lease_generation,status,expires_at,candidate_path,input_identity)
                        select ?,project_id,?,?,?,'AI_REPAIR',head_commit,version,lease_generation,'ACTIVE',now()+interval '10 minutes','/isolated',?::jsonb
                        from source_workspaces where project_id=?
                        """,session,actor,task,attempt,mapper.writeValueAsString(Map.of("migrationRunId",run)),project);
                assertThat(repository.ownEditing(project,report)).isTrue();
                UUID otherActor=UUID.randomUUID();
                db.execute("insert into users(id,username,password_hash,status) values(?,?,'unused','ACTIVE')",otherActor,"isolated-"+otherActor);
                for(String update:List.of("status='EXPIRED'","expected_version=expected_version+1","lease_generation=lease_generation+1","expires_at=now()-interval '1 second'","attempt_id=gen_random_uuid()","input_identity='{}'::jsonb","actor_id='"+otherActor+"'","kind='MANUAL_REPAIR'")) {
                    var savepoint=connection.setSavepoint();
                    db.execute("update source_repair_sessions set "+update+" where id=?",session);
                    assertThat(repository.ownEditing(project,report)).as(update).isFalse();connection.rollback(savepoint);
                }
                for(String status:List.of("FAILED","CANCELLED","SUCCEEDED","QUEUED")) {
                    var savepoint=connection.setSavepoint();
                    db.execute("update tasks set status=? where id=?",status,task);
                    assertThat(repository.ownEditing(project,report)).as(status).isFalse();
                    connection.rollback(savepoint);
                }
                db.execute("update task_runtime_handles set status='CANCEL_REQUESTED' where id=?",attempt);
                assertThat(repository.ownEditing(project,report)).isFalse();
                db.execute("update task_runtime_handles set status='ACTIVE' where id=?",attempt);
                db.execute("update report_review_drafts set review_revision=review_revision+1 where report_id=?",report.reportId());
                assertThat(repository.ownEditing(project,report)).isFalse();
                assertThat(db.fetchOne("select status from tasks where id=?",task).get(0,String.class)).isEqualTo("RUNNING");
            } finally { connection.rollback(); }
        }
    }
}
