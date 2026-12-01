package cn.rvport.backend.database;

import static org.assertj.core.api.Assertions.*;
import cn.rvport.backend.report.ReportRepository;
import cn.rvport.backend.report.review.ReviewWorkspaceRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.sql.DriverManager;
import java.util.*;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** 独立 PostgreSQL 的大快照 SQL 验收；不替代 readiness HTTP 或单元测试。所有夹具最终回滚。 */
@EnabledIfEnvironmentVariable(named="RVPORT_SOURCE_BASELINE_LARGE_TEST",matches="true")
class SourceBaselineLargeQueryTests {
    @Test void largeManifestDoesNotEnterInheritanceOrMigrationQueries()throws Exception {
        try(var connection=DriverManager.getConnection(System.getenv("RVPORT_MIGRATION_TEST_JDBC_URL"),
                System.getenv("RVPORT_MIGRATION_TEST_USERNAME"),System.getenv("RVPORT_MIGRATION_TEST_PASSWORD"))) {
            connection.setAutoCommit(false);
            try {
                var db=DSL.using(connection,SQLDialect.POSTGRES);var mapper=new ObjectMapper().findAndRegisterModules();
                var executed=new java.util.concurrent.atomic.AtomicReference<String>();
                db.configuration().set(new org.jooq.impl.DefaultExecuteListener(){
                    @Override public void executeStart(org.jooq.ExecuteContext context){
                        if(context.query()!=null)executed.set(context.query().getSQL(org.jooq.conf.ParamType.INLINED));
                    }
                });
                db.execute("set local statement_timeout='120s'");
                UUID actor=db.fetchOne("select id from users where username='admin'").get(0,UUID.class);
                UUID project=UUID.randomUUID(),source=UUID.randomUUID(),task=UUID.randomUUID(),report=UUID.randomUUID(),confirmation=UUID.randomUUID(),scan=UUID.randomUUID();
                db.execute("insert into projects(id,name,stage,status,created_by) values(?,'isolated-large-report','PROJECT_CREATED','ACTIVE',?)",project,actor);
                db.execute("insert into source_revisions(id,project_id,revision_type,is_active,created_by) values(?,?,'ARCHIVE',true,?)",source,project,actor);
                db.execute("insert into tasks(id,project_id,type,status,input_snapshot,created_by) values(?,?,'REPORT_GENERATE','SUCCEEDED','{}',?)",task,project,actor);
                new ReportRepository(db,mapper).createEvaluation(report,project,source,task,"独立大快照 SQL 验收",actor);
                db.execute("insert into report_review_runs(report_id,project_id,source_revision_id,mode,context_hash,manifest,configuration_user_id,generation_sequence,publish_state,active) values(?,?,?,'STANDARD','fixed','{}',?,1,'CURRENT',false)",report,project,source,actor);
                db.execute("insert into report_review_drafts(report_id,writable) values(?,true)",report);
                db.execute("insert into report_fix_list_confirmations(id,report_id,draft_version,item_count,reviewed_item_count,confirmed_by) values(?,?,0,138,276,?)",confirmation,report,actor);
                var random=new SplittableRandom(20261130);var evidence=new LinkedHashMap<String,Object>();var expected=new HashMap<UUID,Boolean>();
                for(int index=0;index<828;index++) {
                    UUID item=UUID.nameUUIDFromBytes(("source-baseline-large-"+index).getBytes(java.nio.charset.StandardCharsets.UTF_8));int kind=index%6;
                    String state=kind==0?"PENDING_REVIEW":kind==5?"EXCLUDED":"TO_FIX";
                    var original=new LinkedHashMap<String,Object>();original.put("evidence",Map.of("scannerFindingId","finding:"+index));
                    original.put("migrationState","MIGRATED");original.put("migrationRunId",scan.toString());original.put("migrationResultVersion",2);
                    original.put("migrationPublicationOperationId",scan.toString());original.put("migrationInputSourceRevisionId",source.toString());original.put("migrationResultCommit","a".repeat(40));
                    if(kind==3)original.put("reason","人工补充 "+index);
                    db.execute("""
                            insert into report_review_items(id,report_id,origin,source_type,source_run_id,source_ref_id,identity_hash,evidence_hash,
                                original_snapshot,review_state,restore_state,exclusion_reason,title,title_en,relative_path,start_line,end_line,manual_details,inheritance,created_by)
                            values(?,?,?,?,?,?,?,?,?::jsonb,?,'TO_FIX','明确排除','问题','Finding','main.c',1,1,?::jsonb,?::jsonb,?)
                            """,item,report,kind==3?"MANUAL":"SCANNER",kind==3?null:"KB_FINDING",scan,kind==3?null:item,
                            "identity-"+index,"evidence-"+index,mapper.writeValueAsString(original),state,kind==3?mapper.writeValueAsString(original):null,
                            kind==1?"{\"manualDecision\":true}":"{}",actor);
                    if(kind==2)db.execute("insert into report_review_events(report_id,item_id,actor_id,action,draft_version,after_value) values(?,?,?,'KEEP',1,'{}')",report,item,actor);
                    if(kind==4||kind==5)db.execute("insert into report_fix_list_items(confirmation_id,report_id,item_id,review_state,snapshot) values(?,?,?,'TO_FIX','{}')",confirmation,report,item);
                    expected.put(item,kind>=1&&kind<=4);
                    var text=new StringBuilder(68000);while(text.length()<68000)text.append(Long.toHexString(random.nextLong()));
                    evidence.put(item.toString(),List.of(Map.of("message",text.substring(0,68000),"messageEn","Synthetic distinct evidence "+index)));
                }
                db.execute("update report_review_runs set manifest=?::jsonb where report_id=?",mapper.writeValueAsString(Map.of("displayEvidence",Map.of("items",evidence))),report);
                evidence.clear();
                var size=db.fetchOne("select octet_length(manifest::text) logical_bytes,pg_column_size(manifest) stored_bytes,pg_column_compression(manifest) compression from report_review_runs where report_id=?",report).intoMap();
                assertThat(((Number)size.get("logical_bytes")).longValue()).isGreaterThanOrEqualTo(52_800_000L);
                var reviews=new ReviewWorkspaceRepository(db,mapper);var light=reviews.inheritanceItems(report);assertThat(light).hasSize(828);
                String inheritanceSql=executed.get();assertThat(inheritanceSql).doesNotContain("manifest","displayEvidence");
                for(var row:light) {
                    assertThat(row.get("hasManualDecision")).isEqualTo(expected.get(row.get("id")));
                    assertThat(row).doesNotContainKeys("displayEvidence","displayEvidenceOrigin");
                    @SuppressWarnings("unchecked") var original=(Map<String,Object>)row.get("originalSnapshot");
                    assertThat(original).containsEntry("migrationState","MIGRATED").containsEntry("migrationResultVersion",2);
                    if("MANUAL".equals(row.get("origin")))assertThat(row.get("manualDetails")).isEqualTo(original);
                }
                assertThat(reviews.migrationItemCount(report)).isEqualTo(690);String countSql=executed.get();
                assertThat(reviews.migrationItems(report)).hasSize(828);String migrationSql=executed.get();
                var metrics=new LinkedHashMap<String,Object>();metrics.put("fixture",size);metrics.put("postgres",db.fetchOne("select version()").get(0));
                metrics.put("inheritanceMs",measure(()->reviews.inheritanceItems(report)));metrics.put("migrationCountMs",measure(()->reviews.migrationItemCount(report)));
                metrics.put("migrationItemsMs",measure(()->reviews.migrationItems(report)));
                String old="select i.id,r.manifest->'displayEvidence'->'items'->(i.id::text) display_evidence from report_review_items i left join report_review_runs r on r.report_id=i.report_id where i.report_id=?";
                var point=connection.setSavepoint();long started=System.nanoTime();
                try {metrics.put("oldPlan",db.fetch("EXPLAIN (ANALYZE, BUFFERS) "+old,report).getValues(0));}
                catch(org.jooq.exception.DataAccessException timeout) {connection.rollback(point);assertThat(timeout.sqlState()).isEqualTo("57014");metrics.put("oldPlanError",timeout.sqlState());}
                metrics.put("oldPlanMs",(System.nanoTime()-started)/1_000_000.0);
                metrics.put("inheritancePlan",db.fetch("EXPLAIN (ANALYZE, BUFFERS) "+inheritanceSql).getValues(0));
                metrics.put("migrationCountPlan",db.fetch("EXPLAIN (ANALYZE, BUFFERS) "+countSql).getValues(0));
                metrics.put("migrationItemsPlan",db.fetch("EXPLAIN (ANALYZE, BUFFERS) "+migrationSql).getValues(0));
                Path output=Path.of("target/source-baseline-large-query.json");Files.createDirectories(output.getParent());Files.writeString(output,mapper.writerWithDefaultPrettyPrinter().writeValueAsString(metrics));
                for(String key:List.of("inheritanceMs","migrationCountMs","migrationItemsMs")) {
                    @SuppressWarnings("unchecked") var times=(List<Double>)metrics.get(key);var sorted=new ArrayList<>(times);Collections.sort(sorted);
                    assertThat(sorted.get(18)).as(key+" p95").isLessThanOrEqualTo(1000.0);
                }
                System.out.println("SOURCE_BASELINE_LARGE_QUERY logicalBytes="+size.get("logical_bytes")+" report=target/source-baseline-large-query.json");
            } finally {connection.rollback();}
        }
    }
    private List<Double> measure(Runnable query) {
        query.run();var timings=new ArrayList<Double>();for(int n=0;n<20;n++){long start=System.nanoTime();query.run();timings.add((System.nanoTime()-start)/1_000_000.0);}return timings;
    }
}
