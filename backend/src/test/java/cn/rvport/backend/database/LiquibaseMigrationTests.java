package cn.rvport.backend.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;

@EnabledIfEnvironmentVariable(named = "RVPORT_MIGRATION_TEST_ENABLED", matches = "true")
class LiquibaseMigrationTests {

    @Test
    void migratesEmptyDatabaseAndSeedsDefaultAdmin() throws Exception {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                requiredEnv("RVPORT_MIGRATION_TEST_JDBC_URL"),
                requiredEnv("RVPORT_MIGRATION_TEST_USERNAME"),
                requiredEnv("RVPORT_MIGRATION_TEST_PASSWORD"));
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);

        runLiquibase(dataSource);
        runLiquibase(dataSource);

        assertTablesExist(jdbcTemplate, List.of(
                "users",
                "projects",
                "source_revisions",
                "source_imports",
                "credentials",
                "environments",
                "environment_snapshots",
                "environment_components",
                "tasks",
                "task_events",
                "task_logs",
                "task_runtime_handles",
                "tool_runs",
                "kb_scan_runs",
                "findings",
                "kb_scan_artifacts",
                "system_configs",
                "user_action_tokens",
                "issues",
                "issue_sources",
                "issue_events",
                "reports",
                "report_inputs",
                "recheck_runs",
                "diff_items",
                "build_runs",
                "test_runs",
                "test_comparison_runs",
                "test_comparison_findings",
                "model_profiles",
                "agent_runtimes",
                "model_stage_assignments",
                "report_review_runs","report_review_items","report_review_drafts","report_review_events","report_review_operations",
                "report_fix_list_confirmations","report_fix_list_items","report_ai_review_results","source_revision_manifests",
                "ai_migration_runs",
                "ai_migration_verify_runs",
                "archives",
                "archive_items",
                "audit_logs"));
        assertTablesDoNotExist(jdbcTemplate, List.of(
                "migration_input_sets","migration_input_refs",
                "kb_ai_extension_runs","kb_ai_extension_results",
                "sbom_runs",
                "sbom_components",
                "sbom_analysis_runs",
                "sbom_analysis_result_items",
                "sbom_analysis_artifacts",
                "sbom_package_alias_observations",
                "replacement_candidates",
                "roles",
                "user_roles",
                "project_members",
                "artifacts",
                "test_cases",
                "email_verification_tokens"));

        assertUniqueIndexExists(jdbcTemplate, "report_review_one_current");
        assertUniqueIndexExists(jdbcTemplate, "report_review_one_active");
        assertUniqueIndexExists(jdbcTemplate, "recheck_runs_confirmed_pair_active");
        assertUniqueIndexDoesNotExist(jdbcTemplate, "recheck_runs_project_base_target_nonfailed_uidx");
        assertUniqueIndexExists(jdbcTemplate, "users_username_uidx");
        assertUniqueIndexExists(jdbcTemplate, "users_email_uidx");
        assertCheckConstraintExists(jdbcTemplate, "users", "users_username_length_chk");
        assertUniqueIndexDoesNotExist(jdbcTemplate, "projects_name_uidx");
        assertUniqueIndexExists(jdbcTemplate, "model_profiles_name_uidx");
        assertUniqueIndexExists(jdbcTemplate, "agent_runtimes_type_uidx");
        assertIndexExists(jdbcTemplate, "model_profiles_enabled_idx");
        assertIndexExists(jdbcTemplate, "model_profiles_last_tested_at_idx");
        assertIndexExists(jdbcTemplate, "agent_runtimes_enabled_idx");
        assertCheckConstraintExists(jdbcTemplate, "agent_runtimes", "agent_runtimes_type_chk");
        assertCheckConstraintExists(jdbcTemplate, "model_stage_assignments", "model_stage_assignments_stage_chk");
        assertForeignKeyExists(jdbcTemplate, "model_stage_assignments", "model_stage_assignments_agent_runtime_fk");
        assertCheckConstraintExists(jdbcTemplate, "test_runs", "test_runs_batch_role_chk");
        assertCheckConstraintExists(jdbcTemplate, "test_comparison_runs", "test_comparison_runs_status_chk");
        assertCheckConstraintExists(jdbcTemplate, "test_comparison_findings", "test_comparison_findings_severity_chk");
        assertUniqueIndexExists(jdbcTemplate, "test_comparison_runs_pair_uk");
        assertIndexExists(jdbcTemplate, "test_comparison_runs_project_status_idx");
        assertIndexExists(jdbcTemplate, "test_comparison_findings_run_severity_idx");
        assertIndexExists(jdbcTemplate, "build_runs_context_lookup_idx");
        assertIndexExists(jdbcTemplate, "idx_worker_instances_status_heartbeat");
        assertIndexExists(jdbcTemplate, "idx_task_runtime_handles_worker_non_terminal");
        assertCheckConstraintExists(jdbcTemplate, "stored_artifacts", "stored_artifacts_owner_type_chk");
        assertCheckConstraintContains(jdbcTemplate, "stored_artifacts", "stored_artifacts_owner_type_chk", "BUILD_VALIDATION");
        assertCheckConstraintExists(jdbcTemplate, "ai_migration_verify_runs", "ai_migration_verify_runs_status_chk");
        assertCheckConstraintContains(jdbcTemplate, "ai_migration_verify_runs", "ai_migration_verify_runs_status_chk", "TIMEOUT");
        assertCheckConstraintContains(jdbcTemplate, "tasks", "tasks_type_chk", "AI_MIGRATION_VERIFY");
        assertIndexExists(jdbcTemplate, "ai_migration_verify_runs_migration_run_idx");
        assertIndexExists(jdbcTemplate, "ai_migration_verify_runs_project_created_idx");
        assertUniqueIndexExists(jdbcTemplate, "ai_migration_verify_runs_task_id_key");
        // 0145：VERIFY_REPAIR（任务溯源、API 发布、无 attempt）进 kind CHECK、task/attempt CHECK 与提交 origin CHECK
        assertCheckConstraintContains(jdbcTemplate, "source_repair_sessions", "source_repair_sessions_kind_check", "VERIFY_REPAIR");
        // task/attempt CHECK 全文比对钉住真值表（fix round 1）：VERIFY_REPAIR 必须 task 非空且允许 attempt 空；
        // 其余 kind 保持 task/attempt 同空性。反例（`(task_id IS NULL)=(attempt_id IS NULL OR kind='VERIFY_REPAIR')`）
        // 会拒绝 claimVerifyRepair 的真实行形态（task 非空+attempt 空）——功能带库即死。
        assertCheckConstraintContains(jdbcTemplate, "source_repair_sessions", "source_repair_sessions_task_attempt_check",
                "(((kind = 'VERIFY_REPAIR'::text) AND (task_id IS NOT NULL)) OR ((kind <> 'VERIFY_REPAIR'::text) AND ((task_id IS NULL) = (attempt_id IS NULL))))");
        assertCheckConstraintContains(jdbcTemplate, "source_repair_sessions", "source_repair_sessions_task_required_check", "VERIFY_REPAIR");
        assertCheckConstraintContains(jdbcTemplate, "source_commit_records", "source_commit_records_origin_check", "VERIFY_REPAIR");
        // 真值表行为断言：claimVerifyRepair 行形态可插入；task/attempt 双空与 task 空 attempt 非空的 VERIFY_REPAIR 被拒
        assertVerifyRepairTruthTable(jdbcTemplate);

        Integer adminCount = jdbcTemplate.queryForObject(
                "select count(*) from users where username = 'admin'",
                Integer.class);
        assertThat(adminCount).isEqualTo(1);

        AdminSeed admin = jdbcTemplate.queryForObject(
                """
                select password_hash, is_super_admin, must_change_password, status
                from users
                where username = 'admin'
                """,
                (rs, rowNum) -> new AdminSeed(
                        rs.getString("password_hash"),
                        rs.getBoolean("is_super_admin"),
                        rs.getBoolean("must_change_password"),
                        rs.getString("status")));

        assertThat(admin).isNotNull();
        assertThat(admin.passwordHash()).isNotEqualTo("admin123");
        assertThat(admin.isSuperAdmin()).isTrue();
        assertThat(admin.mustChangePassword()).isTrue();
        assertThat(admin.status()).isEqualTo("ACTIVE");

        Argon2PasswordEncoder encoder = new Argon2PasswordEncoder(16, 32, 1, 1 << 14, 3);
        assertThat(encoder.matches("admin123", admin.passwordHash())).isTrue();

        Integer agentRuntimeCount = jdbcTemplate.queryForObject(
                "select count(*) from agent_runtimes where agent_type in ('CODEX', 'DEEPSEEK_HARNESS', 'OPENCODE')",
                Integer.class);
        assertThat(agentRuntimeCount).isEqualTo(3);
    }

    private static void runLiquibase(DriverManagerDataSource dataSource) throws Exception {
        SpringLiquibase liquibase = new SpringLiquibase();
        liquibase.setDataSource(dataSource);
        liquibase.setChangeLog("classpath:/db/changelog/db.changelog-master.yaml");
        liquibase.afterPropertiesSet();
    }

    /**
     * 0145 task/attempt CHECK 真值表行为断言（fix round 1）：
     * claimVerifyRepair 行形态（kind=VERIFY_REPAIR、task 非空、attempt 空）可插入；
     * task/attempt 双空的 VERIFY_REPAIR 被拒。全在单事务内构造最小外键链（project → revision →
     * workspace → session）后回滚，不污染迁移库。workspace 的 DEFERRABLE FK 在提交时才检查，
     * 事务内 INSERT 会话不受影响。
     */
    private static void assertVerifyRepairTruthTable(JdbcTemplate jdbcTemplate) {
        // 单事务构造外键链后回滚（DriverManagerDataSource 每次取新连接，裸 BEGIN 跨连接不生效）；
        // workspace 的 DEFERRABLE FK 与提交记录同事务互相满足（SourceBaselineMigrationTests 同款）。
        var manager = new org.springframework.jdbc.datasource.DataSourceTransactionManager(jdbcTemplate.getDataSource());
        var transaction = new org.springframework.transaction.support.TransactionTemplate(manager);
        transaction.executeWithoutResult(status -> {
            UUID actor = jdbcTemplate.queryForObject(
                    "select id from users where username='admin'", UUID.class);
            UUID project = UUID.randomUUID();
            jdbcTemplate.update(
                    "insert into projects(id,name,stage,status,created_by) values(?,'verify-repair-truth','PROJECT_CREATED','ACTIVE',?)",
                    project, actor);
            UUID revision = UUID.randomUUID();
            jdbcTemplate.update(
                    "insert into source_revisions(id,project_id,revision_type,is_active,created_by) values (?,?, 'ARCHIVE', true, ?)",
                    revision, project, actor);
            String head = "a".repeat(40);
            jdbcTemplate.update(
                    "insert into source_workspaces(project_id,origin_type,initial_commit,baseline_commit,head_commit,"
                            + "baseline_revision_id,head_revision_id,state,version,baseline_generation,lease_generation,repository_path) "
                            + "values (?, 'ARCHIVE', ?, ?, ?, ?, ?, 'READY', 1, 1, 0, 'private/truth-table')",
                    project, head, head, head, revision, revision);
            jdbcTemplate.update(
                    "insert into source_commit_records(project_id,commit_sha,tree_sha,revision_id,sequence,origin,actor_id,summary,summary_en) "
                            + "values (?,?,?,?,1,'IMPORT',?,'初始','Initial')",
                    project, head, head, revision, actor);
            String insertSession = """
                    insert into source_repair_sessions(id,project_id,actor_id,task_id,attempt_id,kind,expected_head,
                        expected_version,lease_generation,status,expires_at,candidate_path)
                    values (?, ?, ?, ?, ?, ?, ?, 2, 1, 'ACTIVE', now() + interval '5 minutes', 'private/truth')
                    """;
            // claimVerifyRepair 真实行形态：VERIFY_REPAIR + task 非空 + attempt 空 → 通过（钉住回归：
            // 修复前的 `(task_id IS NULL)=(attempt_id IS NULL OR kind='VERIFY_REPAIR')` 误拒本形态）
            UUID verifyTask = UUID.randomUUID();
            jdbcTemplate.update("insert into tasks(id,project_id,type,status,input_snapshot,created_by) values (?,?, 'AI_MIGRATION_VERIFY', 'SUCCEEDED', '{}'::jsonb, ?)",
                    verifyTask, project, actor);
            jdbcTemplate.update(insertSession, UUID.randomUUID(), project, actor, verifyTask, null, "VERIFY_REPAIR", head);
            // 反例：CHECK 违约会中止 PG 事务，两例各自包 SAVEPOINT 局部回滚后再继续
            // 反例 1：VERIFY_REPAIR + task/attempt 双空 → task_required_check 拒绝
            try {
                jdbcTemplate.execute("savepoint counterexample1");
                jdbcTemplate.update(insertSession, UUID.randomUUID(), project, actor, null, null, "VERIFY_REPAIR", head);
                throw new IllegalStateException("VERIFY_REPAIR without task must violate task_required_check");
            } catch (org.springframework.dao.DataIntegrityViolationException expected) {
                jdbcTemplate.execute("rollback to savepoint counterexample1");
            }
            // 反例 2：VERIFY_REPAIR + task 空 + attempt 非空 → task_attempt_check 拒绝
            try {
                jdbcTemplate.execute("savepoint counterexample2");
                jdbcTemplate.update(insertSession, UUID.randomUUID(), project, actor, null, UUID.randomUUID(),
                        "VERIFY_REPAIR", head);
                throw new IllegalStateException("VERIFY_REPAIR with null task and non-null attempt must be rejected");
            } catch (org.springframework.dao.DataIntegrityViolationException expected) {
                jdbcTemplate.execute("rollback to savepoint counterexample2");
            }
            status.setRollbackOnly();
        });
    }

    private static void assertTablesExist(JdbcTemplate jdbcTemplate, List<String> tableNames) {
        for (String tableName : tableNames) {
            assertThat(tableExists(jdbcTemplate, tableName))
                    .as("table %s should exist", tableName)
                    .isTrue();
        }
    }

    private static void assertTablesDoNotExist(JdbcTemplate jdbcTemplate, List<String> tableNames) {
        for (String tableName : tableNames) {
            assertThat(tableExists(jdbcTemplate, tableName))
                    .as("table %s should not exist", tableName)
                    .isFalse();
        }
    }

    private static boolean tableExists(JdbcTemplate jdbcTemplate, String tableName) {
        Integer count = jdbcTemplate.queryForObject(
                """
                select count(*)
                from information_schema.tables
                where table_schema = 'public'
                  and table_name = ?
                """,
                Integer.class,
                tableName);
        return count != null && count > 0;
    }

    private static void assertUniqueIndexExists(JdbcTemplate jdbcTemplate, String indexName) {
        Integer count = jdbcTemplate.queryForObject(
                """
                select count(*)
                from pg_indexes
                where schemaname = 'public'
                  and indexname = ?
                  and indexdef ilike '%unique%'
                """,
                Integer.class,
                indexName);
        assertThat(count).as("unique index %s should exist", indexName).isEqualTo(1);
    }

    private static void assertUniqueIndexDoesNotExist(JdbcTemplate jdbcTemplate, String indexName) {
        Integer count = jdbcTemplate.queryForObject(
                """
                select count(*)
                from pg_indexes
                where schemaname = 'public'
                  and indexname = ?
                  and indexdef ilike '%unique%'
                """,
                Integer.class,
                indexName);
        assertThat(count).as("unique index %s should not exist", indexName).isZero();
    }

    private static void assertIndexExists(JdbcTemplate jdbcTemplate, String indexName) {
        Integer count = jdbcTemplate.queryForObject(
                """
                select count(*)
                from pg_indexes
                where schemaname = 'public'
                  and indexname = ?
                """,
                Integer.class,
                indexName);
        assertThat(count).as("index %s should exist", indexName).isEqualTo(1);
    }

    private static void assertCheckConstraintExists(JdbcTemplate jdbcTemplate, String tableName, String constraintName) {
        Integer count = jdbcTemplate.queryForObject(
                """
                select count(*)
                from information_schema.table_constraints
                where table_schema = 'public'
                  and table_name = ?
                  and constraint_name = ?
                  and constraint_type = 'CHECK'
                """,
                Integer.class,
                tableName,
                constraintName);
        assertThat(count).as("check constraint %s should exist", constraintName).isEqualTo(1);
    }

    private static void assertCheckConstraintContains(JdbcTemplate jdbcTemplate, String tableName, String constraintName, String text) {
        String definition = jdbcTemplate.queryForObject(
                """
                select pg_get_constraintdef(c.oid)
                from pg_constraint c
                join pg_class t on t.oid = c.conrelid
                join pg_namespace n on n.oid = t.relnamespace
                where n.nspname = 'public'
                  and t.relname = ?
                  and c.conname = ?
                """,
                String.class,
                tableName,
                constraintName);
        assertThat(definition).as("check constraint %s should contain %s", constraintName, text).contains(text);
    }

    private static void assertForeignKeyExists(JdbcTemplate jdbcTemplate, String tableName, String constraintName) {
        Integer count = jdbcTemplate.queryForObject(
                """
                select count(*)
                from information_schema.table_constraints
                where table_schema = 'public'
                  and table_name = ?
                  and constraint_name = ?
                  and constraint_type = 'FOREIGN KEY'
                """,
                Integer.class,
                tableName,
                constraintName);
        assertThat(count).as("foreign key %s should exist", constraintName).isEqualTo(1);
    }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required environment variable: " + name);
        }
        return value;
    }

    private record AdminSeed(
            String passwordHash,
            boolean isSuperAdmin,
            boolean mustChangePassword,
            String status) {
    }
}
