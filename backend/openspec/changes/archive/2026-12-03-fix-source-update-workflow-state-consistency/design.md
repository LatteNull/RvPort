## Context

当前 `ProjectService.overview` 在 REPEATABLE_READ 事务中读取源码、Context、近期任务和工作区，再由 `SourceWorkflowGate` 覆盖聚合结果。该 gate 在非 READY 时只设置分析/报告 `canStart=false`，保留旧 `DONE`、原因和完整性字段；源码节点只判断 active revision 是否存在；迁移节点取项目最近一次运行而不匹配输入身份。已有单测甚至要求非 READY 时保留所有 DONE，因此需要一起调整合同与断言。

源码基线设计本身正确：修复只推进 head，用户确认才推进 baseline；旧结果绑定旧版本继续可读。`SourceAnalysisFacts.latest` 已将不满足当前源码资格的结果表达为 STALE，overview 应复用这类资格，不能反过来修改历史记录。项目源码事件已有持久登记和 afterCommit 广播，不以新增事件类型或前端刷新绕过聚合问题。

路径均相对 backend 根；前端只读定位使用 `../frontend/`。需求证据来自用户截图及本地源码，未读取截图所指环境数据库，不能声称已在该环境复现。

## Goals / Non-Goals

**Goals:**

- 统一 sourceWorkspace、节点状态、执行资格、当前报告/清单和推荐阶段，覆盖源码变更到确认新基线的完整循环。
- 保留历史任务、报告、扫描结果、运行级 Git、发布映射和固定 diff；不让旧成功推进新一轮流程。
- 明确 AI 迁移运行、项目提交和报告输入的关联，支持自身编辑与发布后的状态解释。
- 提供可测试的双语响应合同、SSE 刷新顺序和联调夹具；完成 Docker 单元测试、真实覆盖率及隔离 Compose 验收。

**Non-Goals:**

- 不更改 AI 迁移的条目选择、模型配置归属、确认清单要求、Agent/工具实现或运行级 marker/回滚语义。
- 不让知识库、强弱内存序或浮点分析重新强依赖 x86；依赖分析仍要求有效 x86 结果。构建验证和自动化测试顺序不变。
- 不新增跳过状态、工作流执行引擎、公开调试接口、自动基线确认或源码管理 diff 功能。
- 不修改前端、工具、远程或当前用户测试环境；不执行其他 change 的 sync、archive、commit 或部署。

## Decisions

### 1. 当前节点投影与历史执行事实分离

`workflow.stages[].status` 表示当前流程节点，继续使用 PENDING/RUNNING/DONE/BLOCKED；`recentTasks`、任务详情、历史结果及迁移运行详情保留真实生命周期。不增加“已跳过”或修改数据库任务终态。非当前结果不再使节点 DONE，也不把其分析完整性冒充当前完整性。

使用一致的只读事实集合计算节点：工作区 state/version/generation、head/baseline commit/revision、当前执行输入、各域有效性、当前报告及复核摘要、迁移冻结输入和发布映射。复用现有域判断，将抛异常的“要求可执行”与可返回原因的只读资格计算合理拆分；不能用宽泛 catch 把数据库故障伪装成尚未就绪。

不采用“保留 DONE，仅禁用按钮”：该方法已导致此次矛盾。也不采用“重置任务/删除旧结果”：历史事实并未失败。

### 2. 源码状态矩阵与优先级

先判断源码门禁，再判断当前身份有效性，最后映射匹配输入的任务状态。项目基础配置检查和现有主线推荐优先级保留；基础配置有效时，非 READY 推荐 assets。阶段展示顺序不参与推荐。

| 工作区事实 | assets | 四类分析及 report | ai-migration / manual | 原因 |
|---|---|---|---|---|
| 未初始化 | PENDING；首次导入实际进行中可 RUNNING | PENDING，不能开始 | PENDING，不能开始 | SOURCE_WORKSPACE_UNINITIALIZED |
| EDITING | PENDING，提示编辑中 | PENDING，不能开始 | 默认 PENDING；持有本项目有效写会话、输入仍受保护的本轮 AI 任务可 RUNNING | SOURCE_WORKSPACE_EDITING；本轮 AI 运行使用真实运行原因 |
| BASELINE_PENDING | PENDING，提示确认新基线 | PENDING，不能开始 | PENDING，不能新开修复，旧结果可查看 | SOURCE_BASELINE_PENDING |
| RECOVERY_REQUIRED | BLOCKED，提示源码恢复 | PENDING，不能开始 | PENDING，不能新开修复 | SOURCE_WORKSPACE_RECOVERY_REQUIRED |
| READY | DONE | 按各域当前有效输入、结果与任务计算 | 按当前报告、执行输入和迁移适用性计算 | 域原因或有效运行原因 |

`assets.canStart` 不表示“可开始扫描”或“可确认基线”：允许用户进入源码管理处理非 READY 状态，保留其配置入口语义；确认操作使用 `sourceWorkspace.canConfirmBaseline`，其 CAS、权限及恢复限制不变。有源码导入任务时，仅与当前导入匹配的活跃任务可使 assets RUNNING，旧导入不能掩盖后续候选提交。

四类分析、report、ai-migration、manual 在源码阻塞时统一 `canStart=false`。分析字段 `analysisStatus/analysisComplete` 在当前结果不可用时置 null；旧结果自身的 COMPLETE/PARTIAL、覆盖缺口及历史查询保持原值。当前有效 PARTIAL 按原规则表达，不因缺少构建产物伪造 PARTIAL。

已发布新 head 的任务尚在收尾时，当前节点仍以 BASELINE_PENDING 为准，真实收尾状态保留在任务详情。另一版本的 RUNNING、FAILED 或 CANCELLED 不能占用当前节点；只有输入匹配的当前执行可使节点 RUNNING/BLOCKED。自身 EDITING 特例须校验会话、task/run/attempt、租约和固定输入，不能仅凭最近任务类型放行。

放弃编辑后从实际工作区和域有效性重新计算，不强制恢复 DONE，也不强制重跑仍符合既有有效性规则的结果。无源码变化和 marker 不产生候选基线。

### 3. 基线确认与结果适用性

确认成功后，assets 恢复 DONE；四类分析按新 revision、提交及各自 Context/产物身份查询，未获得新结果不能沿用旧 DONE。KB、内存序、浮点在各自条件满足时可开始；依赖分析仍等待匹配的新 x86 结果。报告按合法当前来源判断，不要求四类齐全，也不新增 KB 硬前置。自动链仅按已有固定身份启动，overview 不创建或重投任何任务。

当前报告不可用时，`reportReview` 不得携带旧 CURRENT 摘要，`currentFixList.available=false` 并保留可追溯报告引用及既有失效原因。已有有效报告的待复核、未确认、需重新确认、有效非空/空清单语义不变；报告 DONE 不代表清单确认。结合 SourceAnalysisFacts、ReportInputSelectionPolicy、CurrentFixListResolver 与 WorkflowRecommendationPolicy 验证投影一致性，必要修改限定在此次源码状态传播路径。

### 4. 迁移身份查询和发布关系

当前 `AiMigrationRunView` 不包含完整报告身份，不能继续直接使用 `listRuns(project,0,1)`。增加后端内部轻量查询/投影，选取项目、run/task、状态、sourceRevision、冻结 projectBaseCommit/sourceBaseline、reportId/contextHash、已有 reviewRevision/migrationProjectionVersion 及结果发布元数据。按既有运行和报告有效性规则比较，缺失身份不能猜测为当前；提供明确双语原因且保留历史访问。

按身份过滤后确定该输入的最近运行，而不是读取任意最近历史运行；排序需确定性。同输入的新失败/重试状态不得被更早成功掩盖。查询不反序列化完整任务结果、大报告快照、证据和 diff，不逐项查询报告条目。

| 情况 | 当前工作流含义 |
|---|---|
| READY、源码和当前报告身份匹配、任务运行中 | RUNNING，不能重复开始；按原任务生命周期恢复 |
| 当前任务持有自身 EDITING 会话 | 保留该迁移 RUNNING；扫描和新报告受门禁阻塞 |
| 成功发布项目提交，head != baseline | PENDING / SOURCE_BASELINE_PENDING；说明修复提交已产生、需要确认，不改 SUCCEEDED |
| 确认其发布提交为新基线 | 旧运行仍属于旧输入，不能按 resultCommit 等于新 baseline 推断新轮 DONE |
| READY、无源码变化的成功运行，输入仍有效 | DONE 表示该次迁移执行完成；不声称所有条目修复或构建验证通过 |
| 同源码重新生成报告、Context/投影输入被替换 | 旧运行不再推进当前节点；按现有迁移 readiness 判断新任务资格 |
| 运行失败/取消、仅 marker 或发布尚待恢复 | 不声称项目源码已更新，遵守当前 publicationState 和恢复流程 |
| 人工修复或回滚后发布新项目提交 | 同样进入基线门禁；运行级回滚尚未发布项目时不捏造项目更新 |

自身受控状态变化和第五类迁移来源变化按现有冻结输入/发布恢复协议处理，不因为 overview 查询让执行失败或重跑模型。只读状态计算不调用创建/执行/恢复副作用。创建资格继续使用“当前有效报告 + 可投影条目 + 触发者个人绑定 + 源码门禁”，不增加确认清单前置。人工修复资格仍复用既有服务，不能用 AI 节点覆盖后台人工入口资格。

### 5. 接口与前端对接

不新增 API。`GET /api/projects/{projectId}/overview` 保留阶段 ID、字段与状态枚举；详细原因表与响应片段见 [api-contract.md](api-contract.md)。门禁原因通过已有 `reasonCode/message/messageEn` 表达，不要求前端从某个历史任务自行推断当前状态。所有展示文本同时提供中英文。

`../frontend/src/pages/project-detail/useProjectPipelineData.ts` 将 ai-migration 替换 manual 展示；`../frontend/src/pages/project-detail/Workflow/nodes/index.ts` 固定“按需修复”。后端确保两个原始节点各自准确、共同源码阻塞一致；联调说明指出固定文字、按钮与合并展示应尊重对应事实。本轮不修改这些文件，不承诺后端变更能自动替换前端硬编码文字。

四类 latest 的历史结果及 freshness、readiness、生成/修复请求门禁必须与 overview 一致；不改其路由或结果正文结构。历史可浏览与允许启动新任务分开，禁用启动不能阻止查看固定报告或 diff。

### 6. SSE 与事务一致性

复用 SOURCE_WORKSPACE_UPDATED、SOURCE_COMMIT_UPDATED、SOURCE_BASELINE_UPDATED 及既有任务事件。提交/确认事实和事件同事务登记、成功提交后广播；事件含 workspaceVersion/baselineGeneration/commit/revision。当前 `TaskEventRepository.appendSource` 返回 changedFields=[sourceWorkspace, readiness]，前端已有源码事件后的 overview 重读路径；优先保留并验证该协议，只有真实缺失才补齐既有失效标记，不新增平行事件体系。

overview 保持同一一致性事务读取 sourceWorkspace、当前 Context、节点、清单、报告和事件游标。收到已提交事件后新发起的 overview 应对应该版本或更高版本；并发请求可能返回旧完整快照，但不能在同一响应混入新 workspaceVersion 和旧 DONE。事件不是完整 overview，客户端重新查询权威数据；重复/乱序事件不能按载荷倒退状态，断线按既有游标重放并重新查询。

### 7. 验收与证据

- Java 单元测试覆盖矩阵、原因双语、当前/历史身份、空记录、合法 PARTIAL、真实失败、同输入重试、自身 EDITING、基线确认、同源码换报告、发布映射与无变更。
- PostgreSQL/Compose 验证查询选择和事务切换；源码发布走真实已有人工/AI 发布适配路径，AI 可用本地可控执行夹具，不调用真实模型或 SSH。保持既有执行器隔离合同。
- 验证至少 800 条报告复核项的大快照下 overview 不读取正文/完整条目/差异；记录查询次数、响应体与耗时，防止引入 N+1 和过去的大 JSON 回归。不以集成测试替代单元测试。
- Docker 默认 `mvn -B clean verify`，检查实际 JaCoCo exec/XML/HTML、非零测试/行分母、未加载自有源码；整体及所有实际受影响完整包均至少 90% 行/分支。预期 project、source.baseline、ai.migration；如触及 report.review、workflow、readiness 或 task，同样纳入完整包，不只统计改动行。Python 若受影响按既有完整统计门禁验收。
- 仓库根顺序完整 Compose 构建、一次全部默认服务 `up -d --wait`，专用项目名、网络、卷、端口、镜像标签、账号和本地夹具。先检查解析配置无共享挂载/外部卷/固定名称冲突，再启动；不复用现有 `.env` 的凭据或部署数据。限制构建并发、CPU/内存。导出实际命令、健康/日志、业务断言、覆盖率与失败证据，验证后仅清理本次独立资源。

## Risks / Trade-offs

- [节点从 DONE 变为 PENDING 被理解为丢失历史] → 双语原因说明当前输入已变化；recentTasks 和历史详情保持原终态，提供联调对照夹具。
- [迁移自己持有 EDITING 被错误判为历史或失败] → 只读投影验证会话与固定输入，保留执行器既有自身恢复特例，不修改任务状态。
- [用当前报告大快照匹配身份导致 overview 变慢] → 使用轻量元数据、稳定索引查询和有界查询次数，加入大报告回归。
- [前端合并两个迁移节点与固定文案仍产生误导] → 本轮提供明确对接说明，验收后端 JSON 与权限，不把前端改造算作本轮交付。
- [已有测试锁定旧行为] → 用“原始任务不变、派生节点变化”替换保留所有 DONE 的断言，防止只改界面或只有正向测试。
- [当前工作区其他未提交变更影响构建] → 记录实际源码版本和受影响文件，保留既有工作；不使用旧镜像/覆盖报告冒充本次验证。

## Migration Plan

1. 新增纯判定单元测试与轻量事实查询，接入现有聚合路径；更新本 change 和后端对接文档。
2. 独立 Docker/Compose 验证；不更新用户正在测试的容器。无需清空、迁移或重算历史任务、扫描、报告、Git 对象。
3. 后续获部署授权时更新 API/Worker 同版本，客户端重新查询 overview。回滚镜像仅回退派生展示逻辑，不回滚源码提交或确认事实；本次不执行部署。

## Open Questions

无阻塞产品问题。实施时需核实冻结输入字段和发布映射的实际查询方式、已有索引及 changedFields；若发现必须新增数据库字段或改变执行资格，应先更新设计说明，不静默扩展为迁移规则变更。
