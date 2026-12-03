## MODIFIED Requirements

### Requirement: 推荐必须依据当前有效主线且独立于阶段展示顺序
后端 SHALL 基于项目基础配置、源码管理、知识库扫描、结果评估和迁移修复的当前有效事实计算 overview 的 `workflow.recommendedStageId`，MUST NOT 通过展示数组首个 RUNNING、BLOCKED 或可执行元素确定推荐。推荐 SHALL 表达导航焦点，阶段执行遵守各自权限和 readiness；源码管理资格包含受管理基线稳定性。节点和推荐 SHALL 使用同一源码及输入身份，历史任务成功不得替代当前节点完成。

#### Scenario: 结果评估与专项分析同时就绪
- **WHEN** 基线 READY、普通报告生成条件已满足且浮点精度、强弱内存序或依赖分析也可执行
- **THEN** 推荐 SHALL 为 report，任意调整 `workflow.stages` 顺序后结果 SHALL 相同
- **AND** 各分析的真实状态和 canStart SHALL 保持不变

#### Scenario: 支线正在运行
- **WHEN** 基线 READY、当前报告已就绪且支线分析或前置 x86 构建处于排队或运行状态
- **THEN** 推荐 SHALL 为 report，匹配当前输入的支线运行状态 SHALL 在其节点与任务中保留；历史输入上的运行 SHALL 保留于任务事实，不抢占当前节点

#### Scenario: 项目尚无有效源码
- **WHEN** 项目基础配置有效但尚无活动源码、工作区尚未初始化或当前源码导入仍在执行
- **THEN** 推荐 SHALL 为 assets，不因环境缺失或支线任务抢占

#### Scenario: 已有源码但尚无报告输入
- **WHEN** 项目基础配置和活动源码有效、基线 READY 且不存在满足报告生成条件的有效输入
- **THEN** 推荐 SHALL 为 kb，并保留其实际可执行、运行或阻塞事实
- **AND** MUST NOT 绕过扫描自身语言、工具或配置校验，不新增 x86 硬前置

#### Scenario: 修复提交等待基线确认
- **WHEN** 项目基础配置有效且工作区为 BASELINE_PENDING、EDITING 或 RECOVERY_REQUIRED，即使仍有可读报告和运行中支线
- **THEN** 推荐 SHALL 为 assets，返回对应源码动作和双语原因，四类扫描与报告的 canStart SHALL 与统一门禁一致，节点 SHALL 根据当前有效性投影，不保留旧 DONE 冒充当前完成
- **AND** MUST NOT 伪造任务失败、构建成功、清单确认或新增 SKIPPED，后续构建验证和测试顺序不变

### Requirement: 推荐接口必须兼容现有阶段事实并提供明确联调依据
系统 SHALL 保留 stage ID、展示顺序、status 枚举、canStart、optional 和 currentFixList 的字段结构，继续提供 reportReview 摘要。status SHALL 表达当前输入下的阶段事实，历史任务成功 SHALL 在任务和历史详情中保留，不能覆盖源码门禁。对接文档 SHALL 要求消费服务端推荐，不以旧 KB/x86 覆盖规则重算，并明确源码状态原因与前端迁移合并展示的边界。

#### Scenario: DONE 报告仍被推荐
- **WHEN** 当前有效 report.status 为 DONE 但报告尚未确认
- **THEN** recommendedStageId SHALL 为 report，reportReview SHALL 提供未确认或待复核事实
- **AND** 客户端 SHALL 能从契约辨认推荐不是重新生成授权

#### Scenario: KB 与 x86 均未执行
- **WHEN** 无报告输入且 KB 与 x86 状态同为 PENDING，KB 可执行
- **THEN** 后端推荐 SHALL 为 kb，并提供前端旧规则可能改写为 x86-build 的联调说明及夹具

#### Scenario: 权限和只读一致性
- **WHEN** 用户读取有权限项目的 overview
- **THEN** 推荐、源码状态、节点、复核摘要与当前清单 SHALL 来自同一次只读一致性读取，不调用 Agent 或远程环境
- **AND** 无权限用户 SHALL 沿用现有拒绝规则，不获得报告 ID、确认 ID 或条目计数

## ADDED Requirements

### Requirement: 当前源码状态必须一致投影到受影响节点
后端 SHALL 在同一事实快照内计算 assets、kb、rv-dependency-analysis、memory-order-analysis、floating-point-analysis、report、ai-migration 和 manual 的状态、执行资格、原因码和中英文说明，保留现有阶段 ID 与状态枚举。原任务和历史产物 SHALL 不被派生状态更新改写。

#### Scenario: 新提交待确认
- **WHEN** 新 Git/压缩包导入、AI 或人工修复发布使工作区进入 BASELINE_PENDING
- **THEN** assets 和四类分析、report、ai-migration、manual SHALL 为 PENDING，源码相关原因 SHALL 为 SOURCE_BASELINE_PENDING；分析、报告及新修复 canStart SHALL 为 false
- **AND** assets SHALL 提示确认基线，确认资格由 canConfirmBaseline 表达；不存在自动确认、新扫描或伪造失败
- **AND** 当前不可用的分析字段 analysisStatus/analysisComplete SHALL 为 null，旧结果详情完整性原值保留

#### Scenario: 编辑与恢复
- **WHEN** 工作区为 EDITING 或 RECOVERY_REQUIRED
- **THEN** 分析、报告和新修复 SHALL 为 PENDING 且不可开始，返回 SOURCE_WORKSPACE_EDITING 或 SOURCE_WORKSPACE_RECOVERY_REQUIRED；assets SHALL 分别为 PENDING 或 BLOCKED
- **AND** 唯一经固定输入及有效写会话验证的本轮 AI 迁移可在自身 EDITING 时为 RUNNING，该例外 MUST NOT 开放新的任务创建

#### Scenario: 尚未初始化与导入运行
- **WHEN** 受管理工作区未初始化
- **THEN** 下游节点 SHALL 为 PENDING 且不可开始，提示 SOURCE_WORKSPACE_UNINITIALIZED；assets SHALL 为 PENDING，匹配当前导入的真实活动任务可使 assets 为 RUNNING
- **AND** 旧导入成功或历史 active revision MUST NOT 使未初始化节点为 DONE

#### Scenario: 历史运行仍在收尾
- **WHEN** 源码已产生待确认提交或当前输入已被替换，而旧任务仍在运行或已成功/失败
- **THEN** 节点 SHALL 按当前资格投影，recentTasks、任务详情、历史报告与修复 diff SHALL 保留真实原始事实，不取消、重投或改写任务

### Requirement: 基线确认后必须重新判定各域有效性
后端 SHALL 在确认后的源码 revision、提交和域 Context 下查询当前结果，并复用各域 readiness/latest 资格；不得依据同项目存在旧成功结果判定 DONE，也不得为当前缺少输入返回异常 500。

#### Scenario: 确认新基线但尚未重新分析
- **WHEN** baseline 切换到最新 head 且没有匹配的新分析结果
- **THEN** assets SHALL 为 DONE；四类分析 SHALL 不再沿用旧 DONE，KB/内存序/浮点按各自条件可开始，依赖分析仍要求有效 x86 结果；报告 SHALL 按当前有效来源判断资格

#### Scenario: 合法部分结果与非KB来源
- **WHEN** 基线 READY 且任一受支持来源发布当前合法结果，包括允许纳入的 PARTIAL
- **THEN** 报告 SHALL 按既有策略就绪，不能新增 KB、x86 或全部分析完成前置；原证据缺口和完整性 SHALL 保留

#### Scenario: 当前报告与清单失效
- **WHEN** 源码门禁或 Context 变化使旧报告不再适用当前流程
- **THEN** report SHALL 不因旧成功而 DONE，reportReview SHALL 不返回旧 CURRENT 摘要，currentFixList.available SHALL 为 false 并表达既有失效原因；固定历史报告和清单审计 SHALL 可读

#### Scenario: 当前报告仍有效
- **WHEN** 基线 READY 且当前报告输入有效
- **THEN** 报告生成完成、待复核、未确认、需重新确认、有效非空与空确认清单 SHALL 继续分别表达，不因本次状态修复自动确认或要求 AI 迁移使用确认清单

#### Scenario: 放弃编辑或无源码变化
- **WHEN** 编辑被放弃或有效操作未产生源码变更
- **THEN** SHALL 根据实际工作区和各域既有有效性规则重新计算，不制造候选提交或强制重扫，不无条件恢复历史 DONE

### Requirement: 状态修复必须提供接口对接与独立质量证据
后端 SHALL 保留 overview 和项目事件的现有路由，提供双语字段合同、当前与历史区分及前端合并迁移节点说明；所有自有代码改动 SHALL 具有单元测试，整体及完整受影响模块行/分支覆盖率各至少 90%，包含未加载源码。

#### Scenario: 前端合并入口
- **WHEN** 前端将 ai-migration 用于合并的迁移修复节点
- **THEN** 后端 SHALL 提供准确的原始节点状态与原因，并提供固定“按需修复”文字和启动按钮需要遵守 canStart 的对接说明；本次 MUST NOT 修改前端

#### Scenario: Docker及Compose验收
- **WHEN** 实现交付
- **THEN** SHALL 在独立本地 Docker 实际运行默认单测和覆盖率，验证 JaCoCo exec/XML/HTML 真实非空且包含完整统计范围；缺失或未达 90% 门槛 SHALL 失败
- **AND** SHALL 从仓库根顺序全量构建并一次 Compose up -d --wait 启动所有默认服务，检查健康、日志和代表性业务；不得使用当前用户数据、真实模型、SSH 或远程环境

#### Scenario: 大报告不造成聚合退化
- **WHEN** 项目有至少 800 个复核项和大快照，查询 overview
- **THEN** SHALL 使用轻量元数据及有界查询，不加载报告全文、完整条目、源码或 diff，不引入逐项重复快照提取；记录查询数量和耗时证据
