package cn.rvport.backend.report.review;

import cn.rvport.backend.report.ReportFileContextView;
import cn.rvport.backend.report.ReportOrganizationRepository;
import java.util.UUID;
import org.jooq.DSLContext;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Bean 初始化在消费者及 HTTP 就绪之前完成；逐报告事务和项目锁协调 API/Worker。 */
@Component
@DependsOnDatabaseInitialization
public class ReportQueryProjectionStartup implements InitializingBean {
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(ReportQueryProjectionStartup.class);
    private final DSLContext dsl;
    private final ReviewWorkspaceRepository reviews;
    private final ReportOrganizationRepository files;
    private final TransactionTemplate transaction;
    private final org.springframework.beans.factory.ObjectProvider<liquibase.integration.spring.SpringLiquibase> migration;
    public ReportQueryProjectionStartup(DSLContext dsl,ReviewWorkspaceRepository reviews,ReportOrganizationRepository files,
            PlatformTransactionManager manager,org.springframework.beans.factory.ObjectProvider<liquibase.integration.spring.SpringLiquibase> migration) {
        this.dsl=dsl;this.reviews=reviews;this.files=files;this.transaction=new TransactionTemplate(manager);
        this.migration=migration;
    }
    @Override public void afterPropertiesSet() {
        // 工程注册的是自定义 SpringLiquibase；显式完成其初始化，不能仅依赖 Boot 的检测器。
        // Worker 禁用迁移时 provider 为空，由部署顺序保证 API 已完成迁移。
        migration.getIfAvailable();
        UUID after=null;
        while(true) {
            var reports=dsl.fetch("select d.report_id,r.project_id from report_review_drafts d join report_review_runs r using(report_id) "
                    +"where (?::uuid is null or d.report_id>?) order by d.report_id limit 100",after,after);
            if(reports.isEmpty()) return;
            for(var row:reports) rebuild(row.get("report_id",UUID.class),row.get("project_id",UUID.class));
            after=reports.getLast().get("report_id",UUID.class);
        }
    }
    void rebuild(UUID report,UUID project) {
        long started=System.nanoTime();
        try { transaction.executeWithoutResult(status->{
            reviews.lockProject(project);
            // 等待另一个进程完成后重新检查，避免多 API/Worker 重复解析。
            if(reviews.projectionReady(report)) return;
            var before=reviews.draft(report).orElseThrow();
            var manifest=reviews.manifest(report);
            for(var file:manifest.source().files()) files.upsertFileContext(new ReportFileContextView(UUID.randomUUID(),report,
                    manifest.sourceRevisionId(),file.fileKey(),file.path(),file.contentHash(),file.totalLines(),file.artifactId(),
                    file.contextAvailable(),file.reasonCode(),null));
            reviews.rebuildProjection(report,manifest);
            if(!before.equals(reviews.draft(report).orElseThrow())) throw new IllegalStateException("REPORT_QUERY_PROJECTION_VERSION_CHANGED");
            if(!reviews.projectionReady(report)) throw new IllegalStateException("REPORT_QUERY_PROJECTION_INCOMPLETE");
            log.info("Report query projection ready report={} durationMs={}",report,(System.nanoTime()-started)/1_000_000);
        }); } catch(RuntimeException ex) {
            // PostgreSQL 约束异常可能附带整行正文；启动日志不能泄漏报告内容。
            String reason=java.util.Set.of("REPORT_QUERY_PROJECTION_INCOMPLETE","REPORT_QUERY_PROJECTION_VERSION_CHANGED").contains(ex.getMessage()==null?"":ex.getMessage())
                    ?ex.getMessage():"REPORT_QUERY_PROJECTION_REBUILD_FAILED";
            log.error("Report query projection failed report={} reason={} failureType={}",report,reason,ex.getClass().getSimpleName());
            throw new IllegalStateException(reason);
        }
    }
}
