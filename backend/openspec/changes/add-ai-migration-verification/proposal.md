# add-ai-migration-verification

## Why
迁移验证三步骤（1.AI迁移 2.构建验证 3.自动化测试）的第 2 步"构建验证"目前只能手工 docker run 跑技能，平台无任务/API/产物链路。riscv-verify 技能已完成平台运行模式改造并实测（rvport-skills fork 119b5688，镜像 :verify-test 已入部署栈），需要后端薄接线：对一次 SUCCEEDED 的 AI 迁移运行发起验证运行。

## What Changes
- 新任务类型 AI_MIGRATION_VERIFY + 新表 ai_migration_verify_runs（changeset 0144）
- AiMigrationVerifyRuntime 组合复用迁移执行链（ExecutorContainerService/PiEventStreamParser/取消），容器内跑 riscv-verify 平台运行模式
- workspace 复用迁移 run 仓库 runs/{migrationRunId}，容器 /app/output bind 宿主 output/verify/ 子目录
- 三端点：发起/按迁移运行列表/详情；产物 VERIFY_RESULT/VERIFY_SCAN_RESULT/VERIFY_REPORT（owner=AI_MIGRATION, owner_id=verifyRunId）
- 前端 MigrationRun 区域验证块（发起按钮+日志+摘要）

## Impact
- Affected specs: ai-migration-runtime（verification 能力 delta）、backend-database-design（新表与 CHECK delta）
- Affected code: backend ai/migration 包、task 接线五处、frontend MigrationRun
- Non-goals: marking 回投 report_review_items、REFLOW 修复发布回基线、流水线阶段联动（挂账独立立项）
