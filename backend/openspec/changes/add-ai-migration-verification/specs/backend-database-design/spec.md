# backend-database-design delta

## ADDED Requirements

### Requirement: 构建验证运行必须持久化
后端 SHALL 提供 `ai_migration_verify_runs` 表持久化每次构建验证运行：项目归属、任务引用（UNIQUE）、迁移运行引用（外键 `ai_migration_runs`）、状态（CHECK：PENDING/RUNNING/SUCCEEDED/FAILED/CANCELLED/TIMEOUT）、摘要（jsonb）与时间戳（created_at/started_at/finished_at）；SHALL 建立按迁移运行与按项目的查询索引。

#### Scenario: 运行生命周期写入
- **WHEN** 构建验证创建、开始或终结
- **THEN** SHALL 在 `ai_migration_verify_runs` 写入或更新对应行，终态含摘要；终态收敛由任务域映射兜底

#### Scenario: 枚举约束扩展
- **WHEN** 执行 Liquibase 迁移（changeset 0144）
- **THEN** `tasks_type_chk` SHALL 允许 `AI_MIGRATION_VERIFY` 值，迁移 SHALL 幂等可重放
