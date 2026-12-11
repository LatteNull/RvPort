package cn.rvport.backend.ai.migration;

import cn.rvport.backend.source.baseline.ManagedGitProcess;
import cn.rvport.backend.source.baseline.ManagedSourceGit;
import cn.rvport.backend.source.baseline.SourceLeaseService;
import cn.rvport.backend.source.baseline.SourcePublicationService;
import cn.rvport.backend.source.baseline.SourceWorkspaceRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 编辑器保存即发布的真 PostgreSQL 端到端验证（spec §7 DB 门禁）：
 * MANUAL_REPAIR 记录落库、工作区 head 前进、revision 登记、发布幂等。
 * 运行条件：RVPORT_AI_MIGRATION_DB_TEST=true 且 JDBC 三件套指向已初始化库（LiquibaseMigrationTests）。
 */
@EnabledIfEnvironmentVariable(named = "RVPORT_AI_MIGRATION_DB_TEST", matches = "true")
class EditorPublishDbTests {

    @Test
    void editorSavePublishesManualRepairRecordAndAdvancesHead() throws Exception {
        try (var conn = java.sql.DriverManager.getConnection(System.getenv("RVPORT_MIGRATION_TEST_JDBC_URL"),
                System.getenv("RVPORT_MIGRATION_TEST_USERNAME"), System.getenv("RVPORT_MIGRATION_TEST_PASSWORD"))) {
            conn.setAutoCommit(false);
            try {
                var db = org.jooq.impl.DSL.using(conn, org.jooq.SQLDialect.POSTGRES);
                var mapper = new ObjectMapper().findAndRegisterModules();
                var workspaces = new SourceWorkspaceRepository(db);
                var git = new ManagedSourceGit(new ManagedGitProcess());
                var repoService = new MigrationRepoService();
                UUID actor = db.fetchOne("select id from users where username='admin'").get(0, UUID.class);
                UUID project = UUID.randomUUID(), source = UUID.randomUUID();
                db.execute("insert into projects(id,name,stage,status,created_by) values (?,'editor publish fixture','PROJECT_CREATED','ACTIVE',?)",
                        project, actor);
                db.execute("insert into source_revisions(id,project_id,revision_type,is_active,created_by) values (?,?,'ARCHIVE',true,?)",
                        source, project, actor);

                // ① 项目工作区 + 真实 git 仓库（READY，含基线提交）
                // 生产形态：ManagedSourceGit.initialize 建 bare 仓库，prepare/mktree 经 --git-dir 工作
                // 分目录布局：项目工作区与运行仓库必须相互独立（嵌套会让 snapshotRun 把 .git/runs 当内容扫入 → unsupported）
                Path repository = Files.createTempDirectory("editor-publish-project");
                Path projectRepo = repository.resolve("repository.git");
                Path runsRoot = Files.createTempDirectory("editor-publish-runs");
                Path runsParent = Files.createDirectories(runsRoot.resolve("runs"));
                var projectGit2 = new cn.rvport.backend.source.baseline.ManagedSourceGit(new cn.rvport.backend.source.baseline.ManagedGitProcess());
                projectGit2.initialize(projectRepo);
                Path importSource = Files.createTempDirectory("editor-publish-import");
                Files.createDirectories(importSource.resolve("source"));
                Files.writeString(importSource.resolve("source/a.c"), "original\n");
                var preparedBaseline = projectGit2.prepare(projectRepo, importSource.resolve("source"), null,
                        "初始源码基线 / Initial source baseline");
                String baseline = preparedBaseline.commit();
                var workspace = new cn.rvport.backend.source.baseline.SourceWorkspace(
                        project, "ARCHIVE", baseline, baseline, baseline, source, source,
                        cn.rvport.backend.source.baseline.SourceWorkspace.State.READY, 1, 1, 0,
                        projectRepo.toString());
                workspaces.initialize(workspace, preparedBaseline.tree(), actor, "初始源码基线", "Initial source baseline");

                // ② 迁移运行记录 + 运行仓库（SUCCEEDED，含 ai 提交与运行仓库 head）
                // 注意：MigrationRepoService() 生产构造的 commit() 走 snapshotRun 三树布局（baseline/input/source），
                // 需要 workspace 三目录；source 子树含 .gitignore?——snapshotRun 只写三棵业务树，根级 .gitignore 不入树。
                UUID runId = UUID.randomUUID(), taskId = UUID.randomUUID();
                // FK 前置：复用 gate 库已有 agent_runtimes/model_profiles（agent_type 唯一约束），缺则补插
                UUID profileId = UUID.randomUUID(), runtimeId = UUID.randomUUID(), scanRunId = UUID.randomUUID();
                var existingRuntime = db.fetchOne("select id from agent_runtimes where agent_type='OPENCODE'");
                if (existingRuntime != null) {
                    runtimeId = existingRuntime.get(0, UUID.class);
                } else {
                    db.execute("insert into agent_runtimes(id,agent_type,name,enabled,executable_path) values (?,'OPENCODE','editor-fixture',true,'/usr/bin/pi')",
                            runtimeId);
                }
                var existingProfile = db.fetchOne("select id from model_profiles limit 1");
                if (existingProfile != null) {
                    profileId = existingProfile.get(0, UUID.class);
                } else {
                    db.execute("insert into model_profiles(id,name,enabled,model_provider_type,wire_api,owner_user_id) values (?,'editor-fixture',true,'OPENAI_COMPATIBLE','CHAT',?)",
                            profileId, actor);
                }
                UUID scanTaskId = UUID.randomUUID();
                db.execute("insert into tasks(id,project_id,type,status,input_snapshot,created_by) values (?,?,'KB_SCAN','SUCCEEDED','{}',?)",
                        scanTaskId, project, actor);
                db.execute("insert into kb_scan_runs(id,project_id,task_id,source_revision_id,scope,status,summary) values (?,?,?,?,'{}'::jsonb,'SUCCEEDED','{}'::jsonb)",
                        scanRunId, project, scanTaskId, source);
                db.execute("insert into tasks(id,project_id,type,status,input_snapshot,created_by) values (?,?,'AI_MIGRATION','SUCCEEDED','{}',?)",
                        taskId, project, actor);
                db.execute("insert into ai_migration_runs(id,project_id,task_id,scan_run_id,source_revision_id,status,summary,item_count,done_count,false_positive_count,pending_count,model_profile_id,agent_runtime_id) " +
                                "values (?,?,?,?,?,'SUCCEEDED','{}',1,1,0,0,?,?)",
                        runId, project, taskId, scanRunId, source, profileId, runtimeId);
                Path runRepo = runsParent.resolve(runId.toString());
                var runRepoService = new MigrationRepoService(); // snapshotRun 路径：workspace 三树布局 + .git
                runRepoService.initialize(runRepo);
                Files.createDirectories(runRepo.resolve("baseline"));
                Files.createDirectories(runRepo.resolve("input"));
                Files.createDirectories(runRepo.resolve("source"));
                Files.writeString(runRepo.resolve("baseline/a.c"), "original\n");
                Files.writeString(runRepo.resolve("input/manifest.json"), "{}\n");
                // AI 提交树必须与项目基线树一致（快进语义：aiCommit 树 == 项目 head 树）
                Files.writeString(runRepo.resolve("source/a.c"), "original\n");
                runRepoService.commit(runRepo, "ai", "end", "rvport-agent", "agent-finish", true);

                // ③ saveEdits（真实 bean，无 mock）——工作区 head == 运行仓库 base 树，快进通过。
                // PlatformTransactionManager 用真实 DB 连接的 DataSourceTransactionManager（publish/claim 事务落本库）。
                var dataSource = new org.springframework.jdbc.datasource.SingleConnectionDataSource(conn, true);
                var txManager = new org.springframework.jdbc.datasource.DataSourceTransactionManager(dataSource);
                txManager.setDataSource(dataSource);
                var access = org.mockito.Mockito.mock(cn.rvport.backend.project.ProjectAccessService.class);
                var workspacesRepo = workspaces;
                var sessionsRepo = new cn.rvport.backend.source.baseline.SourceRepairRepository(db);
                var operationsRepo = new cn.rvport.backend.source.baseline.SourcePublicationRepository(db);
                var sourcesRepo = new cn.rvport.backend.source.SourceRepository(db);
                var leases = new SourceLeaseService(workspacesRepo, sessionsRepo, git, txManager,
                        org.mockito.Mockito.mock(cn.rvport.backend.source.baseline.SourceWorkspaceEvents.class));
                var publications = new SourcePublicationService(workspacesRepo, sessionsRepo, operationsRepo,
                        sourcesRepo, git, mapper, txManager,
                        org.mockito.Mockito.mock(cn.rvport.backend.source.baseline.SourceWorkspaceEvents.class));
                var runRepository = org.mockito.Mockito.mock(AiMigrationRepository.class);
                var runView = new AiMigrationRunView(runId, project, taskId, scanRunId, source, "SUCCEEDED",
                        Map.of(), 1, 1, 0, 0, null, null, null, null, null);
                org.mockito.Mockito.when(runRepository.findRun(runId)).thenReturn(Optional.of(runView));
                var historyService = new AiMigrationHistoryService(
                        runRepository, runRepoService, access,
                        org.mockito.Mockito.mock(MigrationStatusWriter.class), null,
                        workspacesRepo, git, leases, publications);
                historyService.initWorkspaceRootForTest(
                        new cn.rvport.backend.ai.migration.executor.AiMigrationExecutorProperties(
                                "container", "rvport-ai-executor:local", "rvport-ai-skills",
                                java.time.Duration.ofHours(2), 1,
                                "https://github.com/zte-riscv/rvport-skills.git", "master",
                                "/var/lib/rvport/ai-skills", "", runsRoot.toString(), runsRoot.toString()));
                // superAdmin=true 跳过项目成员校验（ProjectAccessService mock 放行）
                // baseCommit = 运行仓库 head（即 AI 提交后的树 == 项目基线树 → 快进通过）
                var result = historyService.saveEdits(runId, actor, true, runRepoHead(repoService, runRepo),
                        List.of(Map.of("path", "source/a.c", "content", "manually edited\n")));

                // ④ 断言：发布成功 + MANUAL_REPAIR 记录 + head 前进 + revision 登记
                assertThat(result.get("published"))
                        .as("publish result: %s", result)
                        .isEqualTo("true");
                String projectCommit = String.valueOf(result.get("projectCommit"));
                var repair = db.fetchOne("""
                        select commit_sha from source_commit_records
                        where project_id=? and origin='MANUAL_REPAIR' and commit_sha=?
                        """, project, projectCommit);
                assertThat(repair).as("MANUAL_REPAIR commit record").isNotNull();
                var head = db.fetchOne("select head_commit, version from source_workspaces where project_id=?", project);
                assertThat(head.get("head_commit", String.class)).isEqualTo(projectCommit);
                assertThat(head.get("version", Long.class)).isEqualTo(3L);
                var revision = db.fetchOne("select count(*) c from source_revisions where project_id=?", project)
                        .get("c", Long.class);
                assertThat(revision).isGreaterThanOrEqualTo(2L);

                // ⑤ 幂等：本次 editor 发布产生的操作仅一条（键含本次 runId+runHead，精确隔离）
                String editorKey = "editor-" + runId + "-" + repoService.headHashOrThrow(runRepo);
                var editorOperations = db.fetchOne(
                        "select count(*) c from source_publication_operations where operation_key = ?",
                        editorKey).get("c", Long.class);
                assertThat(editorOperations).isEqualTo(1L);
            } finally {
                conn.rollback();
            }
        }
    }

    private String runRepoHead(MigrationRepoService repoService, Path runRepo) throws Exception {
        return repoService.headHashOrThrow(runRepo);
    }
}
