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

### Requirement: 验证发起资格必须由迁移运行自身谱系判定并拦截零改动迁移

验证发起资格 SHALL 由迁移运行仓库自身谱系判定而非冻结基线一致性：迁移产物提交（`ai-finish`）存在于 run 仓库历史且 `migration_result.json` 含至少一个 `DONE` 条目（全 `NO_WORK_NEEDED` 视为零改动）。零改动迁移（无产物提交或无 `DONE` 条目）SHALL 在发起时以业务错误 `AI_MIGRATION_VERIFY_NOTHING_TO_VERIFY`（400，不可重试）拒绝。人工编辑导致的基线分叉 MUST NOT 锁死验证发起。发起 SHALL 记录当时 run 仓库 HEAD 指纹（`verifiedHead`）供执行摘要与修复通道定位新提交。

#### Scenario: 零改动迁移（全 NO_WORK_NEEDED）
- **WHEN** 迁移运行 `migration_result.json` 条目全部为 `NO_WORK_NEEDED`（或仓库无迁移产物提交）
- **THEN** SHALL 返回 400 业务错误 `AI_MIGRATION_VERIFY_NOTHING_TO_VERIFY`，不创建验证运行与任务

#### Scenario: 人工编辑后仍可发起
- **WHEN** 项目基线因人工编辑与迁移产物提交分叉，但 run 仓库谱系链（产物提交 + DONE 条目）完整
- **THEN** SHALL 允许发起构建验证，不再以基线不一致拒绝

#### Scenario: 发起记录谱系锚点
- **WHEN** 验证发起成功
- **THEN** SHALL 将当时 run 仓库 HEAD 指纹写入任务输入（`verifiedHead`）与执行摘要，git 读取失败时 MUST NOT 阻塞发起

### Requirement: 验证修复必须可预览、可发布且幂等

验证运行结束后，运行仓库内 `verifiedHead` 之后的新提交（reflow 修复）SHALL 可经 fix-diff 端点预览（base/head/files/patch）；SUCCEEDED 的验证运行 SHALL 可将修复补丁发布到项目工作区 head（VERIFY_REPAIR 租约 + patch-apply + 原子回灌），产生源码管理可见的 `VERIFY_REPAIR` 来源提交。发布 SHALL 幂等：补丁已应用（项目 head 未再推进）时重复发布 MUST NOT 产生重复提交，SHALL 幂等成功返回既有提交；项目工作区真实分叉（补丁不再适用且未应用）SHALL 以 409 `SOURCE_WORKSPACE_CHANGED` 拒绝；run 仓库不可读 SHALL 以 409 `AI_MIGRATION_VERIFY_FIX_UNAVAILABLE` 显式拒绝，MUST NOT 静默折算为无修复。

#### Scenario: 修复 diff 预览
- **WHEN** 对已结束的验证运行请求 fix-diff
- **THEN** SHALL 返回 `verifiedHead..HEAD` 区间的 base/head/files/patch；无基线（旧运行）、HEAD 未前进或区间无文件时 SHALL 返回无修复形态（`hasFixes=false`）

#### Scenario: 修复发布成功
- **WHEN** 对 SUCCEEDED 且有修复的验证运行执行发布，项目工作区可干净套用补丁
- **THEN** SHALL 经 VERIFY_REPAIR 租约将补丁应用到项目工作区 head 并原子回灌，返回发布提交；源码管理 SHALL 可见 `VERIFY_REPAIR` 来源记录

#### Scenario: 重复发布幂等
- **WHEN** 同一验证修复再次发布且补丁内容已存在于项目 head（无后续人工推进）
- **THEN** SHALL 幂等成功返回既有项目提交（`published=true`），MUST NOT 产生重复提交或领取租约

#### Scenario: 项目工作区分叉
- **WHEN** 项目工作区已人工推进，修复补丁不再适用（正向预检失败且反向亦不命中）
- **THEN** SHALL 返回 409 业务错误 `SOURCE_WORKSPACE_CHANGED`，不产生租约与提交副作用

#### Scenario: 运行仓库不可读
- **WHEN** 发布时 run 仓库损坏或修复基线不可达
- **THEN** SHALL 返回 409 业务错误 `AI_MIGRATION_VERIFY_FIX_UNAVAILABLE`，MUST NOT 静默放行或静默拒绝

### Requirement: 模型端点断流必须判可重试中断

验证执行中模型端点断流时，agent 输出最后可见行为半截 pi 事件流片段（可解析 JSON 且含 `assistantMessageEvent` 字段；截断致解析失败时退化按原文标记扫描）SHALL 判可重试错误 `AI_MIGRATION_VERIFY_INTERRUPTED`（SHALL 进入重试策略放行范围），MUST NOT 判不可重试的输出无效；摘要中最终行 SHALL 截断保存。非 pi 事件形态的杂行 fail-closed 语义 MUST NOT 改变。

#### Scenario: 半截 pi 事件流尾行
- **WHEN** 容器退出且 stdout 最后一行为截断的 pi 事件 JSON 片段（含 `assistantMessageEvent` 标记）
- **THEN** SHALL 判 FAILED/`AI_MIGRATION_VERIFY_INTERRUPTED`（可重试，重试策略放行），摘要记录截断后的最终行

#### Scenario: 非 pi 形态杂行保持不可重试
- **WHEN** 容器退出且最后一行为不含 pi 事件标记的可解析 JSON 或其他杂行
- **THEN** SHALL 维持既有不可重试判定，MUST NOT 因本能力误放行
