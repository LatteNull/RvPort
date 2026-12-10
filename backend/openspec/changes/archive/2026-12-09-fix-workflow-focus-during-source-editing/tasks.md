## 1. 固定输入事实与行为基线

- [x] 1.1 核对 dev 工作树和后端独立 OpenSpec 根；记录源码版本、受影响文件/完整包、现有测试与 Docker 验收入口，不改其他 change 或用户环境。
- [x] 1.2 对照 design 状态表建立复现单测，证明旧 SourceWorkflowGate 在 head=baseline 的 EDITING 中清空摘要并推荐 assets；拆分旧测试中 EDITING 与 BASELINE_PENDING 的共同断言。
- [x] 1.3 核对 overview、四类分析和报告 readiness/latest 的有效性与执行判断调用链，列出纯租约变化和真实源码/Context 变化的差异及必要改动点。
- [x] 1.4 固定轻量事实输入：工作区 head/base/revision/generation、当前迁移输入身份、会话/attempt、发布登记和任务终态，明确缺失/不可信身份处理，不从运行 Git 或任意历史任务推断。

## 2. 节点投影与推荐修复

- [x] 2.1 实现无新提交 EDITING 的独立投影，保留有效 assets、四类分析状态与完整性、report、reportReview 和 currentFixList；未知或失效结果不补为 DONE。
- [x] 2.2 保留 EDITING 中扫描、报告和冲突修复的 canStart=false 与双语阻塞原因，禁止把暂不可执行转换为 REPORT_CONTEXT_CHANGED 或确认新基线提示。
- [x] 2.3 调整主线推荐优先级，当前有效迁移在 READY 租约前及有效自身 EDITING 时推荐 ai-migration，优先于报告复核/确认和支线，独立于 stages 顺序。
- [x] 2.4 实现人工编辑与终态待释放/身份失效会话的导航和原因：head=baseline 时推荐 manual 查看修复，不伪造 AI RUNNING，不放开冲突动作。
- [x] 2.5 保留真实 BASELINE_PENDING、EDITING 叠加既有候选、RECOVERY_REQUIRED 与未初始化的安全投影；仅已登记 head!=base 表达候选，恢复与编辑期间不可确认。
- [x] 2.6 核对当前迁移查询的 source/report/projection/session/actor/attempt/fencing 身份，保留失效反例和非触发者授权查看语义，不改变迁移输入选择/确认规则。

## 3. 读取、发布及事件一致性

- [x] 3.1 对齐 overview、四类分析 readiness/latest 的当前结果与执行阻塞语义；保证直接新建及显式旧 revision 请求不能绕过现有 API/Worker/发布门禁。
- [x] 3.2 对齐报告 readiness/latest、复核摘要与确认清单资格，保留纯编辑期间真实摘要；真实 Context、草稿或基线变化仍失效，不自动确认清单。
- [x] 3.3 核对失败/取消的 abort 与终态租约清理、NO_CHANGES 路径，补齐必要修正；清理前临时禁用、清理后重新计算，不凭空制造候选提交。
- [x] 3.4 核对已发布后 ref/任务终态/投影收尾失败及恢复，按持久操作和 head 展示候选/恢复，不因 FAILED 吞掉提交，不重跑模型或重复发布。
- [x] 3.5 保持源码 SSE 类型与事务边界，验证领取/释放/无变化为工作区事件，真实提交/确认为对应事件；刷新返回一致版本，查询无写入或恢复副作用。
- [x] 3.6 维护 interface-contract.md 及后端既有对接文档，提供双语原因、DONE+canStart=false、推荐 ai-migration 合并展示和六组脱敏联调夹具，不修改前端。

## 4. 单元测试与质量门禁

- [x] 4.1 为 SourceWorkflowGate 补齐状态表测试：READY、EDITING 两种 head/base、BASELINE_PENDING、RECOVERY_REQUIRED、UNINITIALIZED、历史有效/失效/缺失结果和分析完整性保留。
- [x] 4.2 为推荐策略及聚合补齐租约前/中迁移优先、报告待复核/未确认/需再确认/非空和空清单、支线运行、数组重排、项目缺失及构建测试顺序回归。
- [x] 4.3 为迁移服务/仓储补齐当前与历史运行混排、同输入最新失败、报告替换、过期会话、终态 task、actor/task/runId/attempt/version/generation 不匹配及非触发者访问测试。
- [x] 4.4 为各域读取和门禁补齐纯编辑有效、真实 Context 失效、直接请求拒绝、个人配置差异、跨项目权限、历史报告/diff 可读及只读无副作用测试。
- [x] 4.5 为发布/清理/SSE 补齐失败、取消、NO_CHANGES、第五来源改变 Context、登记前后故障、幂等恢复及重复/乱序事件测试，断言真实提交计数与任务终态。
- [x] 4.6 在 Docker 使用当前源码运行默认后端单测和 clean verify：仓库根构建 `docker build --target unit-test -t rvport-workflow-editing-unit:local -f backend/Dockerfile .`，以独立命名容器和明确 CPU/内存上限运行默认入口，保存真实命令与 surefire 结果，不以定向测试代替默认测试。
- [x] 4.7 导出并核对当前 JaCoCo exec/XML/HTML；整体及完整受影响包行/分支均至少 90%，覆盖未加载自有源码，列明合法排除与零分母；不足时补有效断言后重验，不降低门槛或缩小范围。
- [x] 4.8 在独立容器验证缺失执行数据/XML 的覆盖率门禁确实失败，并核对测试数、覆盖率分母及报告时间，保存命令、退出码与报告路径。

## 5. 独立本地 Compose 与生命周期验收

- [x] 5.1 建立仅本次使用的 Compose 项目、网络、卷、测试账号和回环端口，配置本地可控 Agent/执行器夹具及资源上限；禁止使用用户测试数据、真实模型凭据、SSH 或远程环境，不新增公开调试路由。
- [x] 5.2 从仓库根完整顺序构建 Compose 全部默认服务并以一次独立 `docker compose ... up -d --wait` 启动，核对执行器自检完成、服务健康、Worker 注册和日志，记录实际参数/镜像源码身份。
- [x] 5.3 使用真实服务/仓储链准备已确认基线、扫描和报告，分别在迁移排队、RUNNING 未领租约和 Agent 暂停的 EDITING 时读取 overview/readiness/latest，断言聚焦迁移、有效结果及摘要保留、无确认提示、重复/冲突执行受阻。
- [x] 5.4 在独立资源演练发布前失败和取消，观察清理前后状态及 SSE；演练 NO_CHANGES 和仅运行 marker，断言无空提交/提交事件/基线提示，并验证第五来源变化的报告有效性。
- [x] 5.5 演练真实发布、发布后收尾故障与恢复、幂等重试和基线确认；验证候选从实际登记产生、恢复前禁确认、恢复后可确认、不重跑模型、确认后旧结果按域失效。
- [x] 5.6 演练人工编辑、原有候选上继续编辑、失效会话、并发读取、SSE 断线重放与乱序，验证同一响应完整快照、历史报告/diff 可读及非触发者/无权限用户隔离。
- [x] 5.7 在至少 800 条复核项和大快照下比较改动前后 overview/readiness 的 SQL 数量及延迟，确认未新增完整展示正文读取、逐条大快照提取或 N+1；保留既有轻量身份/人工决定继承查询，按现有性能约束验收并记录数据规模与资源。
- [x] 5.8 回归无活动迁移的标准报告、可选源码分析、依赖分析 x86 条件及构建验证→自动化测试顺序；保存代表性业务结果和所有失败/恢复证据。

## 6. 交付检查与清理

- [x] 6.1 汇总状态矩阵、夹具、实际命令、单测结果、整体/受影响模块行和分支覆盖率、Compose 健康与业务证据；未执行或失败项保持未完成。
- [x] 6.2 检查变更仅限后端，未修改前端、工具、远程及用户测试环境，未改迁移输入规则、数据库状态和验证顺序；校验 OpenSpec 及文档相对链接。
- [x] 6.3 导出私有报告后按本次资源清单清理临时容器、网络、卷及不再需要的验收镜像，保留用户资源；全部任务和验证完成后再给出 sync/archive 阶段交接命令。
