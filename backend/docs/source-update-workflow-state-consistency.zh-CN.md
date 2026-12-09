# 源码更新后的工作流状态与前端对接

本文对应 `fix-source-update-workflow-state-consistency` 及 `fix-workflow-focus-during-source-editing`。源码、报告和任务的历史事实保留，overview 描述当前输入下的流程状态。源码编辑期间的六组实际对接片段见 [联调夹具](fixtures/workflow-source-editing.json)，仅包含独立合成项目的公开状态字段。

## 状态边界

| 源码工作区 | assets | 四类分析、报告和新修复 | 主线推荐 |
|---|---|---|---|
| 未初始化 | PENDING；当前首次导入可为 RUNNING | PENDING，不可开始 | assets |
| EDITING，head=baseline | DONE，提示编辑占用 | 保留当前基线有效结果、完整性及报告摘要；新动作不可开始 | 当前有效自身迁移为 ai-migration，否则 manual 查看/等待释放 |
| EDITING，head!=baseline | PENDING，有既存候选但暂不可确认 | PENDING，不可开始 | assets |
| BASELINE_PENDING | PENDING，提示确认最新提交 | PENDING，不可开始 | assets |
| RECOVERY_REQUIRED | BLOCKED，提示恢复 | PENDING，不可开始 | assets |
| READY | 按当前导入及活动源码计算 | 按各域当前 Context、结果及创建资格计算 | 使用既有主线策略 |

四类分析为 KB、依赖、强弱内存序和浮点精度。新提交待确认、未初始化或恢复阻塞下清空节点的 `analysisStatus/analysisComplete`；head=baseline 的 EDITING 保留当前有效字段，canStart=false 不代表结果失效。历史结果中的完整性和缺口不变。`assets.canStart` 保持 nullable，确认按钮使用 `sourceWorkspace.canConfirmBaseline` 和既有 CAS 协议。

`recentTasks` 可以仍包含 SUCCEEDED 或 RUNNING。这些是任务事实，不是把当前节点改回 DONE 的依据。源码事件不修改任务终态，不取消、重投或重新调用 Agent。

## 当前迁移的识别

只读取有界持久元数据，匹配项目、源码 revision、项目 baseline/head commit、baselineGeneration、报告 ID、Context、reviewRevision 和 migrationProjectionVersion；同输入按创建时间和 ID 确定性选择最近运行。项目发布映射不能指向其他项目或不匹配的基线/head。

工作区 `workspaceVersion` 是写操作 CAS 版本，不作为分析输入代际：放弃编辑使版本递增，但没有修改源码时不凭此强制重扫。

自身 EDITING 还需 task/run/actor、实际 TASK handle、有效租约、会话 expectedHead/expectedVersion/leaseGeneration 和固定报告身份均匹配。过期、取消、其他任务、旧报告和旧投影不能借用该例外。

没有当前匹配运行时返回 PENDING。完整历史身份已变化使用 `AI_MIGRATION_CONTEXT_CHANGED`；历史身份不完整使用 `AI_MIGRATION_INPUT_IDENTITY_UNAVAILABLE`；没有历史使用 `AI_MIGRATION_MISSING`。原因提供 `message/messageEn`。`canStart` 另外检查当前访问者的个人 AI_MIGRATION 绑定，保持既有可投影扫描条目规则，不增加确认清单要求，不读取其他用户密钥。

有效的无变化/合法部分成功可以表示“执行完成”，不等于问题全部解决。marker、运行级 Git 提交和任务成功本身都不能证明项目 head 已发布。历史报告、运行级 base/result 和 diff 继续走原有固定版本接口。

## 报告、推荐与轻量查询

overview 接入 `ReportWorkflowService` 与 `WorkflowRecommendationPolicy`，报告生成、待复核、未确认、需重新确认、有效非空确认清单及空清单保持区分。真实候选、未初始化或恢复阻塞下 `reportReview=null`，`currentFixList.available=false`，保留 reportId 供追溯；无新提交的 EDITING 保留当前有效报告和清单，available 不代替启动修复的 canStart。READY 下 Context 不匹配的历史报告不作为当前完成。

`ReportInputSelectionPolicy.identity` 与完整生成共享来源筛选和 Context 哈希规则，不调用逐项 findings 查询；第五来源只读取运行 ID、状态、已协调的结果版本与发布操作身份，不读取 entries、summary 或 artifact 正文。overview 不调用报告生成 readiness 的继承预览，也不读取报告 manifest、完整复核条目、源码正文或 diff。

当前有效 AI 迁移在排队、领取租约前及有效自身编辑中优先推荐 ai-migration；没有该活动迁移时，结果评估已就绪优先推荐 report，支线运行不抢占。KB、内存序、浮点精度仍允许源码分析；依赖分析仍要求有效 x86 结果；后续构建验证与自动化测试顺序不变。

## SSE 与前端

与最新上游合并后，overview 的迁移资格复用 `AiMigrationReportSource.readiness()` 的轻量可投影计数，与 readiness 和创建入口一致：带有效位置的人工条目可以参与迁移，扫描条目继续遵守现有投影过滤规则；不退回仅统计 SCANNER 的旧查询，也不增加确认清单前置。

沿用 `source.commit.updated`、`source.baseline.updated`、`source.workspace.updated`，`changedFields=[sourceWorkspace,readiness]`。事件在事务提交后广播；overview 的源码状态、节点、报告和事件游标处于同一 REPEATABLE_READ 事务。

收到事件或断线重放时重新读取 overview 和相关 readiness/latest。重复、乱序事件只触发权威重读，不用旧事件载荷覆盖新状态。保留“查看历史”入口，`canStart=false` 仅限制当前新任务。

本次没有修改前端。前端合并迁移节点时需要保留 ai-migration 与 manual 各自的资格；不要从 recentTasks 回填完成状态。当前迁移节点固定“按需修复”文案应改为服务端双语原因；KB/x86 的旧推荐覆盖规则也不能改写后端推荐。相关文件是 `../frontend/src/pages/project-detail/useProjectPipelineData.ts` 和 `../frontend/src/pages/project-detail/Workflow/nodes/index.ts`。

## 验收映射

| 夹具 | 自动验证入口 |
|---|---|
| F01 当前基线与历史混排 | AiMigrationWorkflowRepositoryTests、AiMigrationWorkflowServiceTests、独立 HTTP 基础流程 |
| F02 AI 发布候选 | SourceWorkflowGateTests、ProjectServiceTests、HTTP 发布前后 overview 与历史任务 |
| F03 人工保存/再导入 | SourceWorkflowGateTests、既有发布/导入单测、HTTP 人工保存 |
| F04 仅确认新基线 | SourceBaselineConfirmationServiceTests、HTTP NONE 确认与旧报告读取 |
| F05 两类自动报告链 | SourceAnalysisChain 单测、HTTP KB_STANDARD/KB_AI_ENHANCED |
| F06 自身 EDITING | AiMigrationWorkflowServiceTests、SourceWorkflowQueryDatabaseTests 的有效/失效 handle、会话和租约 |
| F07 报告/Context/投影/身份缺失 | SourceWorkflowQueryDatabaseTests、AiMigrationWorkflowServiceTests |
| F08 无变化、marker、失败取消、回滚恢复 | 既有 AiMigrationGitRuntime、MigrationRollback、MigrationPublicationRecovery、SourceAiPublication 单测及独立验收 |
| F09 未初始化/编辑/恢复 | SourceWorkflowGateTests 状态矩阵；HTTP EDITING 与放弃编辑 |
| F10 事件、重放、一致性 | ProjectServiceTests、TaskEventServiceTests、SourcePublication 单测及 HTTP SSE/权威重读 |
| F11 PARTIAL、非 KB 和确认语义 | ReportInputSelectionPolicyTests、ReportWorkflowServiceTests、WorkflowRecommendationPolicyTests |
| F12 800+ 条及大快照 | 独立 PostgreSQL 与 HTTP 性能记录；轻量 SQL 断言 |
| F13 权限与个人绑定 | ProjectServiceTests、AiMigrationWorkflowServiceTests 与独立账号 HTTP 拒绝路径 |

单元测试与覆盖率使用默认 `mvn clean verify`，数据库验收另行启用，不能混入默认覆盖率数据。所有环境与凭据仅属于本次独立本地资源。实际验收结果与命令记录在 change 的 `verification.md`，未通过的任务保持未勾选。


## 编辑期间状态修正

编辑事件不等于提交事件；只有登记 head 与 baseline 不同才有候选。发布前失败、取消及 NO_CHANGES 不制造候选；已发布后的收尾失败保留真实候选，恢复期间不能确认。查询不负责释放会话或重跑任务。

overview、报告 readiness/latest 对 `currentFixList` 使用相同的工作区读取投影：无新提交的 EDITING 保留真实确认版本及资格；待确认提交、恢复或未初始化状态撤销当前资格，保留历史报告 ID。`available=true` 不代替执行门禁，也不会自动确认清单。节点解释字段使用 `message/messageEn`。

项目级 SSE 的实际事件名为 `source.workspace.updated`、`source.commit.updated`、`source.baseline.updated`。收到工作区编辑事件后仍应刷新，按完整的 overview 快照决定导航，不直接把事件解释为回退源码管理。
