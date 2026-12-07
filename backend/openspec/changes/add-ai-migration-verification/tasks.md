# add-ai-migration-verification Tasks

> 摘要自实施计划 `docs/superpowers/plans/2026-12-07-ai-migration-verify-backend.md` Task 2–7；细节以计划与 `docs/superpowers/specs/2026-12-07-ai-migration-verify-backend-design.md` 为准。

## 1. 数据库与生成（本 change Task 1，随本提交交付）

- [x] 1.1 Liquibase 0144：`ai_migration_verify_runs` 表 + `tasks_type_chk` 追加 `AI_MIGRATION_VERIFY`
- [x] 1.2 容器内 LiquibaseMigrationTests（新库两次迁移）+ jOOQ codegen，生成 `AiMigrationVerifyRuns`
- [x] 1.3 openspec change 四件套（本 change）

## 2. 任务接线七处 + Service 发起链

- [ ] 2.1 `RvPortTaskTypes` 加 `AI_MIGRATION_VERIFY`；`TaskMetadataResolver` domain/resourceType/resourceId 三处 case；`TaskDomainFinalizationRepository.DOMAINS` 加收敛条目
- [ ] 2.2 `SourceTaskGate.TYPES` 归组；`ExecutorOrphanRecovery` 类型过滤扩两值集合
- [ ] 2.3 `AiMigrationVerifyInput`、`AiMigrationVerifyRepository`；`AiMigrationService` 加 createVerification/listVerifications/getVerification（SUCCEEDED 校验、git 模式 workspace 可判定、并发 409）

## 3. VerifyRuntime

- [ ] 3.1 `AiMigrationVerifyRuntime`：组合复用容器执行段（ExecutorContainerService/PiEventStreamParser/取消注册），挂载迁移 run 仓库，`/app/output` bind `output/verify/`
- [ ] 3.2 `AiMigrationVerifyHandler` 自注册；verify 专用提示词常量（平台约束 + baseline 口径句 + 单行合同）

## 4. 结果校验器 + 重试策略

- [ ] 4.1 `AiMigrationVerifyResultValidator`：stdout 最后一行合同（DONE/FAIL:*）、verify_result.json 解析、PASS/PARTIAL→SUCCEEDED、FAIL→FAILED、rounds>5 告警
- [ ] 4.2 `TaskErrorCode` 加 verify 码；`TaskRetryPolicy` 不可重试码配置

## 5. 产物入库 + Controller 三端点

- [ ] 5.1 `AiMigrationVerifyArtifacts`：VERIFY_RESULT/VERIFY_SCAN_RESULT/VERIFY_REPORT 入库（owner=AI_MIGRATION，owner_id=verifyRunId）
- [ ] 5.2 `AiMigrationController` 三端点（发起/按迁移运行列表/详情），权限照既有 requireProjectAccess 模型

## 6. 前端 MigrationRun 验证块

- [ ] 6.1 API client 三方法 + 类型；`VerificationPanel` 组件（发起按钮+日志+摘要）挂入 MigrationRun；vitest 覆盖

## 7. 全量回归 + 门禁 + 冒烟准备

- [ ] 7.1 容器内 `mvn verify` 全量 + jacoco 90/90
- [ ] 7.2 前端 vitest + tsc + 生产构建
- [ ] 7.3 冒烟清单写入 notes（真实 SUCCEEDED 迁移 run → 发起 verify → 三产物入库 → API/前端可见）
