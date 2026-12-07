# ai-migration-runtime delta

## ADDED Requirements

### Requirement: 发起构建验证运行必须校验迁移运行资格与工作区可用性

后端 SHALL 仅在目标 AI 迁移运行状态为 `SUCCEEDED` 且其持久仓库（`runs/{migrationRunId}/`，含 `.git`、`source/`、`input/scan_result.json`）可用时允许创建 `AI_MIGRATION_VERIFY` 验证运行；非 git 模式迁移运行 SHALL 以明确业务错误拒绝，不进入任务队列。同一迁移运行存在进行中（PENDING/RUNNING）验证运行时 SHALL 拒绝重复发起。

#### Scenario: 迁移运行未成功
- **WHEN** 对状态非 SUCCEEDED 的迁移运行发起验证
- **THEN** SHALL 返回 400 业务错误 `AI_MIGRATION_VERIFY_RUN_NOT_SUCCEEDED`，不创建验证运行与任务

#### Scenario: 非 git 模式迁移运行
- **WHEN** 迁移运行无持久仓库（`runs/{migrationRunId}/.git` 不存在）
- **THEN** SHALL 返回业务错误 `AI_MIGRATION_VERIFY_WORKSPACE_UNAVAILABLE`，发起即拒

#### Scenario: 并发发起
- **WHEN** 该迁移运行已存在 PENDING 或 RUNNING 的验证运行
- **THEN** SHALL 返回 409 业务错误 `AI_MIGRATION_VERIFY_ALREADY_RUNNING`

#### Scenario: 成功发起
- **WHEN** 资格与工作区校验全部通过
- **THEN** SHALL 先生成 verifyRunId 再创建任务，`ai_migration_verify_runs` 行与 `AI_MIGRATION_VERIFY` 任务经 inputSnapshot 关联

### Requirement: 验证执行必须在迁移工作区内跑 riscv-verify 平台运行模式

后端 SHALL 以执行器容器在迁移运行仓库内执行 riscv-verify 平台运行模式：容器 `/app/output` SHALL bind 到宿主 `runs/{migrationRunId}/output/verify/` 隔离子目录，与迁移产物天然隔离；执行日志 SHALL 经 PiEventStreamParser 进任务日志，取消 SHALL 注册协作取消资源；验证运行结束（含失败与取消）后由终态收敛映射回写 `ai_migration_verify_runs`。

#### Scenario: 输出目录隔离
- **WHEN** 组装容器挂载
- **THEN** 容器 `/app/output` SHALL 对应宿主 `output/verify/` 子目录，技能写出的 `verify_result.json` 落在 `output/verify/` 下，MUST NOT 混入迁移产物目录

#### Scenario: 取消与超时
- **WHEN** 收到取消或超出执行预算
- **THEN** SHALL 终止容器并按取消/超时语义落终态，清理不阻塞终态写入

### Requirement: 验证结果必须经合同校验后入库三产物

后端 SHALL 校验 agent stdout 最后一行 ∈ {`DONE`, `FAIL: *`} 与 `/app/output/verify_result.json`（存在且可解析）：最终行 `DONE` 且结果 `PASS`/`PARTIAL` SHALL 判验证运行 SUCCEEDED；`FAIL:*` SHALL 判 FAILED 并在 summary 记录最终行与原因；容器退出且无合同行 SHALL 判可重试错误；`reflow.rounds > 5` SHALL 视为异常防御告警（SUCCEEDED 但 summary 带 `roundsExceeded=true`）。SUCCEEDED 的验证运行 SHALL 将 `VERIFY_RESULT`（verify_result.json）、`VERIFY_SCAN_RESULT`（marking 副本）、`VERIFY_REPORT`（验证报告目录打包）三类产物以 owner=`AI_MIGRATION`、owner_id=verifyRunId 入库。

#### Scenario: 结果为 FAIL
- **WHEN** stdout 最后一行为 `FAIL: <原因>`
- **THEN** 验证运行 SHALL FAILED，summary 记录最终行与原因，不产出成功产物

#### Scenario: 容器中断无合同行
- **WHEN** 容器退出且 stdout 无 DONE/FAIL 合同行（如 429 类中断）
- **THEN** SHALL 判可重试错误（由 TaskRetryPolicy 放行），MUST NOT 判 SUCCEEDED

#### Scenario: rounds 超限防御
- **WHEN** verify_result.json 中 reflow.rounds > 5 且最终行 DONE
- **THEN** 验证运行 SHALL SUCCEEDED，summary 带 `roundsExceeded=true` 告警

#### Scenario: 产物入库
- **WHEN** 验证运行 SUCCEEDED
- **THEN** 三类 artifactType（VERIFY_RESULT/VERIFY_SCAN_RESULT/VERIFY_REPORT）SHALL 全部入库并经既有产物下载链可获取
