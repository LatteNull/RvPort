## Context

本 change 属于 backend 独立 OpenSpec 根。以下代码路径均相对 backend 根，仓库根命令另行注明。

`AiMigrationRuntimeService` 在 `agentRuntime.run()` 前调用 `SourceAiPublicationService.begin()`。`SourceWorkspaceRepository.acquireLease()` 只更新 EDITING、工作区版本与租约代数，不修改项目 head/baseline。实际项目提交由 `SourcePublicationService` 校验和登记；运行级 Git marker、候选 source 树及 checkpoint 均不代表已发布项目提交。

`ProjectService.overview()` 在只读一致性事务内聚合各域事实，再由 `SourceWorkflowGate.apply()` 将非 READY 状态统一投影为源码待处理，清空报告摘要和确认资格并推荐 assets。现有测试和主规范明确要求 EDITING 推荐 assets，构成此次错误的直接来源。`WorkflowRecommendationPolicy` 也未优先考虑领取租约前的有效 AI 迁移。报告 readiness/latest 已分别具有生成资格与报告事实，不能用整体放开源码门禁来修复展示。

## Goals / Non-Goals

**Goals:**

- 编辑占用不自动失效已确认基线的有效结果；当前迁移被准确聚焦。
- 执行门禁、结果有效性、基线确认资格各自计算并在读取接口间一致。
- 发布失败、取消、无变化及恢复均按持久事实计算，不制造新基线提示或抹掉已发布提交。
- 保留权限、输入身份、fencing、幂等与历史读取；提供前端可直接使用的合同和独立验收证据。

**Non-Goals:**

- 不修改前端、工具、远程环境或当前用户测试环境，不调整迁移输入投影/确认规则或模型选择。
- 不增加 x86/KB 硬前置，不改变构建验证及自动化测试顺序，不自动确认、扫描或生成报告。
- 不新增数据库状态、公开调试路由、独立基础设施或 CI/E2E 平台。生命周期验收仅为本地隔离夹具。

## Decisions

### 1. 分离三个判定维度

复用持久事实，不用 state 一个字段替代全部判断：

1. **新提交**：登记的 `headCommit != baselineCommit`，即 `hasPendingBaseline`。不使用运行仓库 HEAD、task SUCCEEDED、租约版本变化或 diff 是否存在推断。
2. **结果有效性**：各域固定 source revision、baseline generation、Context、输入摘要及发布状态；报告再核对草稿、投影及确认版本。无新提交的 EDITING 本身不改变这些身份。
3. **执行资格**：继续使用源码 READY 门禁和各域 readiness。EDITING 时拒绝新扫描、报告及冲突修复，canStart=false；有效结果仍可读取。领取租约前保持已有并发创建规则，同一迁移不得重复创建/执行，不引入全局排队锁。

`currentFixList.available` 表示清单是否匹配当前有效报告/草稿，不是启动修复授权。编辑期间保留真实 confirmationId、itemCount、draftVersion 与 reportReview；manual/ai-migration 的 canStart 负责执行禁用。不得把暂不可执行改成 REPORT_CONTEXT_CHANGED，也不强行把本来失效的清单设为 available。

替代方案：只修改 recommendedStageId 会留下 DONE 清空与读取接口冲突；允许 EDITING 通过 requireReady 会破坏并发保护，均不采用。

### 2. 源码状态投影与推荐优先级

下表假设项目基础配置和已确认基线有效；缺失初始化仍走 assets，RECOVERY_REQUIRED 属于排障导航，不等于确认新基线。

| 工作区与实际事实 | 源码/扫描/报告 | 迁移与推荐 | 执行与确认 |
|---|---|---|---|
| READY，当前有效迁移 PENDING/QUEUED/RUNNING，尚未领取租约 | 保留各域有效状态 | ai-migration RUNNING，推荐 ai-migration | 同一迁移不可重复启动；其他动作遵循现有资格 |
| EDITING，head=baseline，有效自身 AI 会话 | assets DONE；有效分析 DONE/PARTIAL 字段保留；有效 report DONE，复核摘要保留 | ai-migration RUNNING，推荐 ai-migration | 新分析/报告/冲突修复禁用；canConfirmBaseline=false |
| EDITING，head=baseline，人工会话 | 有效基线和结果保留 | 不伪造 AI RUNNING；推荐 manual 作为现有修复查看入口 | 同上，导航不是保存或创建授权 |
| EDITING，head=baseline，任务已终态但租约待释放、会话过期或身份不能确认 | 有效结果保留，不能假装迁移在运行 | 推荐 manual，说明编辑会话待释放；需要修复基础设施才进入既有恢复状态 | 不提示新基线，未释放前不放开执行 |
| BASELINE_PENDING，head!=baseline | 延续新提交待确认的节点失效投影 | 推荐 assets，旧迁移终态保留于历史 | canConfirmBaseline=true，扫描/报告/新修复禁用 |
| EDITING，head!=baseline（例如在待确认提交上继续人工编辑） | 不恢复旧结果为当前完成 | 推荐 assets 表达确有候选，但说明当前仍在编辑 | hasPendingBaseline=true，canConfirmBaseline=false |
| RECOVERY_REQUIRED，任意 head/base 关系 | 延续安全阻塞投影，历史可读 | 推荐 assets 排障 | 禁止执行/确认；仅 head!=baseline 时有候选事实 |
| abort/取消清理/NO_CHANGES 后 READY，head=baseline | 重新计算真实有效性 | 移除活动迁移抢占，按报告/修复/验证主线推荐 | 不创建候选，不强制重扫 |
| 已登记不同 head，但任务收尾失败或恢复中 | 按真实已发布提交/恢复状态投影 | assets，不因 FAILED/CANCELED 吞掉候选事实 | 恢复前不能确认，恢复成功后可确认 |

有效迁移优先于报告待复核、未确认、有效清单、支线运行和 stages 排序；不越过项目/源码缺失、真实待确认提交及恢复安全门禁。推荐保持 `ai-migration`，前端现有合并规则可映射为迁移修复，不在后端伪造 manual RUNNING。

`SourceWorkflowGate` 对 EDITING+head=baseline 单独处理：保留状态、analysisStatus/analysisComplete 和摘要，只覆盖受阻动作的 canStart 与原因。assets 保留 DONE 并说明编辑中，不能显示“可以开始/确认新基线”。无当前有效结果的节点仍保持真实 PENDING/BLOCKED，不从历史任意补齐 DONE。

### 3. 保留严格的当前运行身份

复用 `AiMigrationWorkflowRepository.current/ownEditing` 的项目、源码 revision、项目基线/head、generation、报告 ID/Context、reviewRevision 和 migrationProjectionVersion 匹配。EDITING 中还要求当前 RUNNING task、ACTIVE 且未过期的 AI_REPAIR session、actor/task/runId、expectedHead/version、lease generation 与当前 attempt handle 一致。

READY 且未领取租约时，不要求尚不存在的编辑会话；只能使用匹配当前输入的活动运行。旧源码、旧报告、旧 attempt、失效会话或更早成功都不能抢占。查看者不必是触发者：项目访问权限允许查看的人应看到相同导航事实，不能依赖仅会话拥有者可见的 `sourceWorkspace.session` 推断状态。个人模型配置仍只影响该查看者的新建资格，不影响真实任务归属。

### 4. 生命周期与报告变化的边界

- 发布前失败/取消：候选修改不公开，按已有 attempt-aware abort/终态清理释放租约；短暂 EDITING 只表示清理未完成。查询不执行恢复或改写任务。
- NO_CHANGES：释放会话，不增加 commit、baseline generation 或 SOURCE_COMMIT_UPDATED；重新按各域身份计算状态。
- 成功迁移可能作为第五类报告来源改变报告 Context，即使没有源码变化。此时允许推荐重新评估/报告失效，不允许伪造新源码基线或无条件恢复旧报告 DONE。
- 持久提交登记早于任务终态。收尾/ref 更新失败时，以 operation/publication 与数据库 head 判定；沿用恢复日志、幂等映射和 fencing，不重新运行模型，不撤销已公开提交。
- 真正确认新基线后继续现有失效和自动链规则，本 change 不扩大“编辑结果保留”到跨 revision/generation。

### 5. 接口、原因与 SSE 合同

详细字段与夹具要求见 [接口契约](interface-contract.md)。保持现有路由与结构；readiness 返回当前动作阻塞，latest 返回当前/历史结果与既有 freshness，overview 以同一输入身份聚合。不同请求间允许真实版本推进；同一响应必须是完整旧快照或完整新快照。

复用 SOURCE_WORKSPACE_EDITING、SOURCE_BASELINE_PENDING、SOURCE_WORKSPACE_RECOVERY_REQUIRED 和 AI_MIGRATION_RUNNING/OWN_EDITING。需要区分“会话待释放”时提供准确中英文字段，不让失败任务显示“迁移执行中”。若实现需要额外原因码，须同步合同和测试，不增加 status 枚举。

SSE 沿用 SOURCE_WORKSPACE_UPDATED（领取/释放/无变化）、SOURCE_COMMIT_UPDATED（实际发布）和 SOURCE_BASELINE_UPDATED（确认），事务登记、提交后广播。编辑事件保留并触发刷新，不能通过抑制事件掩盖错误投影。重放和乱序按事件游标/工作区版本重新查询，事件不承载源码或密钥。跨项目权限、非触发者读取及当前环境隔离均要验证。

### 6. 测试、性能与验收

先更新与 EDITING 混用的旧单测，再覆盖状态表及身份反例。使用真实仓储/数据库的独立生命周期夹具验证：领取租约前、Agent 被受控暂停时、失败/取消清理前后、NO_CHANGES、实际发布与收尾故障恢复、确认基线后。可控 Agent/执行器仅用于独立本地夹具，通过生产服务链调用，不新增公开故障注入 API，不调用真实模型或 SSH。

默认后端单测与 JaCoCo check 在 Docker 运行。整体及完整受影响包（至少 project、source.baseline、ai.migration，以及实际改动的 report.review/workflow/分析包）行和分支均至少 90%，包含未加载源码，禁止缩小统计范围；核对 exec、XML、HTML 非空与当前执行对应，报告缺失门禁必须失败。现有整体未达标时如实处理，不标记完成。

本地独立数据库准备至少 800 复核项与大报告，确认 overview/readiness 不加载报告正文、全量条目或 diff，不引入逐项查询；记录与改动前相同资源下的 SQL 数量/耗时。全量 Compose 从仓库根按顺序构建，以一次 `up -d --wait` 启动全部默认服务（包括执行器构建自检完成依赖），检查服务健康、Worker 注册、日志与代表业务。隔离名称、网络、卷、端口及账号，不使用用户 .env/数据或远程资源；结束后清理本次资源并保留私有验收报告。

## Risks / Trade-offs

- [客户端把 DONE 当成可执行] → 合同明确 status、canStart、推荐分别解释；提供 DONE+canStart=false 夹具，本轮不改前端。
- [仅 EDITING 推断当前迁移会误认失效任务] → 保留严格运行/会话/attempt 身份判断与负例。
- [无变化迁移的第五来源改变报告 Context] → 不强行保持所有 DONE；按现有报告有效性返回，单独验收。
- [取消后短暂等待租约回收] → 保留安全门禁和待释放原因，以现有清理机制恢复；读取端不得释放租约。
- [扩大读取查询导致大报告变慢] → 仅轻量身份/摘要查询，保留现有大快照性能约束。

## Migration Plan

无需业务数据迁移或枚举变更；先同步本 change 的行为规格、实现状态投影和只读契约，再完成测试与独立验收。部署后通过已有 SSE/overview 刷新得到新语义，无需重建历史报告。回滚应用版本即可恢复旧投影，但会重新出现 EDITING 提前回退；不得回滚持久提交、基线或任务审计数据。本轮不执行任何实际部署。

## Open Questions

没有阻塞提案的产品决策。实施时核对各域 latest 对 EDITING 的具体投影和终态租约清理的实际时序，必要修改限于本设计语义；如果发现需要改变迁移输入规则或新增基础设施，应另行提出，不混入本 change。
