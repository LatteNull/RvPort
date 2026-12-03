## Why

源码产生新提交后，overview 已返回 `BASELINE_PENDING` 并推荐源码管理，却仍将旧知识库扫描和最近一次 AI 迁移显示为 `DONE`，报告节点也缺少一致的阻塞说明。当前实现混用了历史任务成功与当前源码流程有效性；仅刷新 SSE 或页面无法修正响应中的矛盾。

## What Changes

- 基于同一源码、基线和报告事实，统一源码管理、四类分析、结果评估、AI 迁移及人工修复的当前节点状态、`canStart`、原因码和中英文说明。
- 工作区未初始化、编辑中、待确认新基线及恢复中时，明确当前动作，禁止历史成功结果冒充当前完成；保留真实历史任务状态、固定源码、报告、确认清单审计及修复 diff。
- 基线确认后重新匹配源码 revision、提交及输入 Context；AI 迁移同时匹配冻结报告身份和投影身份，区分有效运行、自身受控编辑、已发布待确认、无源码变化及历史运行。
- 保留现有任务执行、重试和发布门禁；overview 的导航与状态不增加 KB、x86 或确认清单硬前置，不改变后续构建验证与自动化测试顺序。
- 复用项目级源码 SSE，验证事务提交后重读 overview 的一致性、断线重放和重复事件；提供前端合并迁移节点及固定提示文案的对接契约与夹具，本轮不改前端。
- 补充正常、边界、异常及并发状态切换单元测试，整体和完整受影响模块行/分支覆盖率各至少 90%，执行独立本地 Docker 与全量 Compose 验收。

## Capabilities

### New Capabilities

无。扩展现有后端工作流、迁移和源码发布合同。

### Modified Capabilities

- `workflow-mainline-recommendation`：源码状态优先级、当前节点状态投影、历史与当前分离、基线确认后的重新计算及前端字段合同。
- `ai-migration-runtime`：overview 中迁移运行的当前适用性和历史事实分离，保留现有创建、运行、发布与结果语义。
- `source-repair-publication`：源码事件与权威 overview 重读的一致性、幂等重放和历史读取保护。

## Impact

- 仅后端独立 OpenSpec 根；文件路径以 backend 根为参照。主要涉及 `project/ProjectService`、`ProjectWorkflowStatusService`、`ProjectOverviewResponse`、`source/baseline/SourceWorkflowGate`、源码查询/发布/事件、AI 迁移轻量身份查询及相关测试。
- 复用扫描、报告当前结果判定和迁移资格判断，避免另一套有效性算法；不查询大报告正文或扫描完整清单计算 overview。
- 保留 overview 路径、阶段 ID、状态枚举及 SSE 事件类型。修正现有状态语义与双语说明；前端须依据当前节点事实展示，不用历史成功覆盖当前状态。详细字段合同见设计及对接文档。
- 不改数据库历史任务终态，不自动确认基线，不迁移或删除历史记录；原则上无需结构迁移。不开新分支，不修改前端、工具源码、远程或当前用户测试环境。
- 当前未提交的 Codex 修复独立保留；本 change 不包含其实现或归档。提案阶段只写本 change 文档，实施与验收另行执行。
