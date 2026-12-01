# ai-migration-git-history Specification

## Purpose

TBD - created by archiving change add-ai-migration-git-history. Update Purpose after archive.

## Requirements

### Requirement: 迁移运行必须持有任务级 git 仓库并以基线提交初始化

每个迁移运行 SHALL 在持久 workspace 目录（`{workspaceRoot}/runs/{runId}/`）下持有独立 git 仓库；仓库 SHALL 在首次物化时初始化，并在 `source/`（agent 可改）与 `baseline/`（原始副本）物化完成后打基线提交（`type=manual stage=init src=rvport-init reason=first-init`）。后续重试 SHALL 复用同一仓库，MUST NOT 重新 init 或丢弃既有历史。

#### Scenario: 首次运行初始化
- **WHEN** 迁移运行首次创建 workspace
- **THEN** 后端 SHALL `git init` 并完成 `source/` 与 `baseline/` 物化
- **AND** SHALL 产生恰好一条基线提交，提交内 source/ 与 baseline/ 的源码树均等于冻结项目基线源码，运行仓库根不等于项目仓库根

#### Scenario: 重试复用仓库
- **WHEN** 同一 runId 的任务失败后重试
- **THEN** 后端 SHALL 在既有仓库上继续（agent 启动前以 marker 提交记录上次中断：`intermediate-user-stop` 或 `intermediate-error`）
- **AND** 既有历史条目 SHALL 完整保留

#### Scenario: 基线完整性
- **WHEN** 执行后校验输入完整性
- **THEN** SHALL 校验基线提交对象未被改写（agent 或外部不得改写历史）
- **AND** 校验失败 SHALL 以确定性错误失败该运行（沿用不可重试语义）
#### Scenario: 两级仓库身份
- **WHEN** 创建或恢复受管理项目的运行仓库
- **THEN** SHALL 固定 projectBaseCommit/sourceRevision 与运行 initialCommit 的映射；首次从不可变提交物化，重试不覆盖已有 source/ 修改或历史
- **AND** 运行提交 MUST NOT 直接作为项目 head，项目发布只导出经校验 source 子树并生成项目单父提交

### Requirement: 提交信息必须使用白名单化的结构化四元组

迁移仓库内所有提交的首行 message SHALL 匹配 `Save type:{type} stage:{stage} src:{src} reason:{reason}`；type SHALL 取自 `{manual, ai, marker}`，stage 取自 `{init, before, after, start, end, marker}`，src 取自 `{rvport-agent, rvport-init, rvport-boundary}`，reason 取自 `{first-init, agent-start, agent-finish, intermediate-user-stop, intermediate-error, stage-end-success, stage-end-error, stage-end-cancel}`。回滚专用 reason=migration-rollback SHALL 仅由回滚端口以 marker/marker/rvport-boundary 组合生成并可解析；其他白名单外组合 SHALL 拒绝提交并记录任务日志。提交由 worker 侧统一执行（`user.name` 固定为运行归属任务框架标识），执行器容器内 MUST NOT 执行 git 提交。

#### Scenario: 提交被解析为数据
- **WHEN** 历史查询读取提交
- **THEN** SHALL 依据正则把 message 解析为四元组并映射展示标签（如 `agent-finish` →「agent 完成」）
- **AND** 无法解析的历史遗留提交 SHALL 以原始 message 呈现并标记为未分类

### Requirement: 关键节点必须强制留痕（marker 提交）

agent 启动前和运行终态 SHALL 留下 marker；正常结束且有源码修改时 SHALL 留下 agent-finish 实体提交，无改动时 MAY 由终态 marker 承担锚点。marker 可在无改动时以 --allow-empty 产生，也可能含部分代码。取消/失败路径 SHALL 尝试在终态前留痕，失败记录明确诊断但不得阻塞终态落库；marker 不等于校验成功或项目发布。

#### Scenario: 零改动失败仍可审计
- **WHEN** agent 立即失败且未改动任何文件
- **THEN** 历史 SHALL 仍包含 `agent-start` 与 `stage-end-error` 两条 marker
- **AND** 终态按原失败语义落库，不受 marker 提交影响
#### Scenario: marker不等于发布成功
- **WHEN** marker 含部分源码修改，或 agent-finish 后结果校验失败
- **THEN** SHALL 保留运行审计，MUST NOT 因提交标签或存在提交就更新项目 head；失败/取消现场不自动发布
- **AND** 校验成功但 source 树无变化 SHALL 返回 NO_CHANGES，不生成项目空提交

### Requirement: 运行结束必须派生完整源码快照与补丁序列产物

运行终态为 SUCCEEDED 时，后端 SHALL 从仓库 HEAD 派生并入库两类新产物：`MIGRATION_SOURCE`（`source/` 全量 tar，含 sha256 校验，对象存储制品）与 `MIGRATION_PATCH_SERIES`（`git format-patch` 基线提交到 HEAD，`--binary` 支持二进制文件，`git am` 可完整重放）。既有 `MIGRATION_DIFF` SHALL 改由 `git diff <base> HEAD --binary` 派生（排除规则等价于现 `--exclude` 集合），三者的生成 MUST NOT 改动条目结果校验合同。

#### Scenario: 快照与补丁可独立还原
- **WHEN** 用户下载 `MIGRATION_SOURCE` 与 `MIGRATION_PATCH_SERIES`
- **THEN** 前者解包即得修改后完整源码
- **AND** 后者在对应运行仓库基线布局上 `git am` 后与运行 HEAD 树一致；下载元数据 SHALL 明确运行级补丁布局，不承诺可直接应用到项目根

#### Scenario: 兼容视图
- **WHEN** 既有消费方（前端补丁视图、归档候选）读取 `MIGRATION_DIFF`
- **THEN** 内容 SHALL 与旧 `diff -ruN` 口径兼容（unified=3、等价排除集），无需消费方变更
#### Scenario: 制品与发布身份
- **WHEN** 结果成功发布或回滚生成新版本制品
- **THEN** SHALL 记录运行 base/result、project base/result、source 树摘要及结果/制品版本；运行制品与项目源码映射可校验，旧版本保留

### Requirement: 历史查询必须基于 reflog 并支持按提交读取文件

`GET /api/ai-migrations/{runId}/history` SHALL 返回基于 HEAD reflog 的提交点列表（时间倒序）：每项含完整与短 hash、四元组解析标签、分类、时间、首行 message、`isCurrent`。被 reset 丢弃但被历史、报告或发布映射引用的提交 SHALL 由受控引用保护并保持列出与读取，不能只依赖 reflog 的 gc 窗口。`GET /api/ai-migrations/{runId}/repo-file?path&ref` SHALL 返回指定 ref 下该文件内容；路径校验 SHALL 沿用 source path 安全规则（拒绝越界与符号链接），`ref` 缺省为 HEAD。

#### Scenario: 回滚后历史仍完整
- **WHEN** 运行被 hard reset 到早期提交
- **THEN** history SHALL 仍包含 reset 前的提交点
- **AND** 各自 `isCurrent` SHALL 唯一指向当前 HEAD

#### Scenario: 越界路径拒绝
- **WHEN** `path` 请求仓库外路径或穿越符号链接
- **THEN** SHALL 返回统一业务错误，MUST NOT 泄露服务器真实路径
#### Scenario: 项目提交与运行历史分离
- **WHEN** 查询运行 history/repo-file 或项目 commits
- **THEN** SHALL 明确运行 SHA 与项目 SHA，运行条目可带发布映射；未发布候选不能通过项目接口探测，历史运行 ref 读取不因 reset 失去可达性

### Requirement: 回滚原语必须重建派生产物且不改终态语义

`POST /api/ai-migrations/{runId}/rollback` SHALL 支持 `working-tree`（丢弃未提交改动：checkout + clean）、`commit`（reset --soft 到指定 hash，保留工作区内容差异）、`hard`（reset --hard + clean 到指定 hash）。回滚成功后后端 SHALL 重新派生 `MIGRATION_SOURCE`、`MIGRATION_DIFF` 与 `MIGRATION_PATCH_SERIES`（新版本制品入库，旧制品保留为历史版本）并更新 run 摘要的 `doneCount`/`pendingCount` 计数以反映新 HEAD。回滚 MUST NOT 修改 `ai_migration_runs.status`（SUCCEEDED 运行回滚后仍为 SUCCEEDED），MUST NOT 改写扫描域或历史报告 manifest；SHALL 按 migration-report-loop 协调可变迁移状态投影及其版本。仅运行归属人或超级管理员可调用，操作 SHALL 写审计日志。

#### Scenario: 回滚后重取产物
- **WHEN** 用户对 SUCCEEDED 运行执行 `hard` 回滚到基线提交
- **THEN** 后端 SHALL 落库新版本 `MIGRATION_DIFF`（内容为空差异）与 `MIGRATION_PATCH_SERIES`
- **AND** run 状态 SHALL 保持 SUCCEEDED
- **AND** 历史 SHALL 新增 marker 提交记录回滚事件
#### Scenario: 已发布运行向前回退
- **WHEN** 非活动运行的 hard 回滚持有有效项目租约，expectedProjectHeadCommit/expectedWorkspaceVersion 匹配且 head 等于其最后生效发布映射
- **THEN** SHALL 从目标运行 source 树生成 AI_REVERT 项目单父提交，baseline 不动，产生待确认和 SSE；MUST NOT reset 项目 refs 或抹去后续历史
- **AND** 若已有其他提交推进 head SHALL 拒绝冲突，树相同不创建项目提交，回到基线内容但 SHA 不同仍需确认

#### Scenario: 运行现场与项目结果分离
- **WHEN** working-tree/soft 只改变运行现场或指针
- **THEN** SHALL 保留现有运行语义并返回 runViewVersion，不把未提交代码发布，不覆盖 effectivePublicationVersion 对应的项目迁移状态
- **AND** soft 后 marker SHALL 保持目标 HEAD 树及 index/工作树差异，MUST NOT 通过 git add -A 把保留的差异重新提交；运行制品只按明确已提交 ref 派生

#### Scenario: 回滚中断与重放
- **WHEN** 目标树/制品已准备但数据库、项目发布、运行 ref 对齐尚未全部完成
- **THEN** SHALL 以持久操作日志和幂等键恢复，期间禁止冲突写入并表达 RECOVERY_REQUIRED，不能提前报告成功；旧制品与运行终态保持

### Requirement: workspace 清理必须保留仓库与派生所需内容

运行结束后清理 SHALL 仅移除可再生临时物（`.migrate_verify/`、`.prompt.txt`、执行器侧脚本产物）；`source/`、`baseline/`、`.git` 与 input 校验所需文件 SHALL 保留。仓库保留策略 SHALL 可配置（默认保留全部；上限条数触发时按最旧运行整仓删除，删除前 SHALL 确认产物已入库，且无报告、项目发布映射、基线、历史保留策略或在途会话引用；仍有引用不得仅因数量超限删除）。

#### Scenario: 清理不伤历史
- **WHEN** SUCCEEDED 运行结束触发清理
- **THEN** `git log` 历史完整、`MIGRATION_SOURCE` 可重新派生
- **AND** 临时物不存在
