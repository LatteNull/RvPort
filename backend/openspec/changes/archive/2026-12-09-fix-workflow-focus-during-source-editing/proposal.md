## Why

AI 迁移领取源码编辑租约后，尚未发布新提交，overview 就把源码、扫描和报告节点重置并推荐源码管理，导致用户被提示确认一个不存在的新基线。当前规范也将 EDITING 与 BASELINE_PENDING 混用，需要将编辑占用、当前结果有效性和实际提交变化分开，避免只修推荐字段而留下互相矛盾的接口状态。

## What Changes

- 当前输入上有效的 AI 迁移排队或运行时，推荐 `ai-migration`（前端既有合并展示为迁移修复），覆盖领取租约之前和有效自身 EDITING 会话期间。
- 无待确认新提交的 EDITING 保留当前基线有效的源码、四类分析、报告和复核摘要；独立返回执行禁用原因，禁止重复启动，不把 canStart=false 等同于结果失效。
- 仅实际登记的项目 head 与 baseline 不同才表达待确认新基线；运行 Git marker、候选文件、租约版本增长不构成新基线。恢复故障可引导源码管理排障，但不伪造确认资格。
- 覆盖发布前失败、取消、无源码变化、已发布后收尾失败、租约释放及恢复，维持真实输入身份、发布记录与任务终态各自的语义。
- 统一 overview、readiness、latest 与项目级 SSE 后刷新契约，保留历史报告和修复 diff；补齐前端对接说明及状态夹具。
- 增加 Docker 单元测试、整体及受影响模块至少 90% 行/分支覆盖率、独立完整 Compose 和生命周期验收。

## Capabilities

### New Capabilities

无新增独立业务能力。

### Modified Capabilities

- `workflow-mainline-recommendation`：编辑期间的主线焦点、结果事实与执行资格分离，以及跨读取接口一致性。
- `ai-migration-runtime`：当前有效迁移的运行优先级、租约前后身份校验及发布/终态边界。
- `source-repair-publication`：编辑、无变化、失败及发布恢复后的源码事件与权威刷新语义。

## Impact

- 后端涉及 `SourceWorkflowGate`、`WorkflowRecommendationPolicy`、`ProjectWorkflowStatusService`、`AiMigrationWorkflowService/Repository`、源码资格查询、报告摘要与各域 readiness/latest 的调用链；发布、租约及 SSE 路径按验收发现的必要范围调整。
- 保持既有接口路径、stage ID、状态枚举和字段结构，使用既有 `canStart`、工作区原因和双语说明；不增加公开调试接口、数据库业务状态或基础设施。
- 不改变迁移输入选择/确认规则、个人模型归属、发布 fencing、可选 x86 规则、构建验证与自动化测试顺序。
- 本阶段只创建后端 change 文档；实施保持 dev，仅修改后端，不修改前端、工具源码、远程环境或当前用户测试环境。验收资源独立创建并清理。
