# 工作流主线推荐规范

## Purpose

规定项目 overview 如何依据当前有效主线、报告复核和确认清单事实计算导航推荐，同时保持各阶段独立执行条件、历史可追溯性及后续验证顺序。

## Requirements

### Requirement: 推荐必须依据当前有效主线且独立于阶段展示顺序
后端 SHALL 基于项目基础配置、源码管理、知识库扫描、结果评估和迁移修复的当前有效事实计算 overview 的 `workflow.recommendedStageId`，MUST NOT 通过展示数组首个 RUNNING、BLOCKED 或可执行元素确定推荐。推荐 SHALL 表达导航焦点，阶段执行遵守各自权限和 readiness；源码管理资格包含受管理基线稳定性。节点和推荐 SHALL 使用同一源码及输入身份，历史任务成功不得替代当前节点完成。仅编辑租约导致的执行阻塞 MUST NOT 被当成已确认基线结果失效。项目及源码有效且无待确认提交/恢复阻塞时，匹配当前输入的活动 AI 迁移 SHALL 优先于报告复核与确认状态、清单分流和支线任务，推荐 ai-migration。

#### Scenario: 结果评估与专项分析同时就绪
- **WHEN** 基线 READY、没有当前有效的活动 AI 迁移、普通报告生成条件已满足且浮点精度、强弱内存序或依赖分析也可执行
- **THEN** 推荐 SHALL 为 report，任意调整 `workflow.stages` 顺序后结果 SHALL 相同
- **AND** 各分析的真实状态和 canStart SHALL 保持不变

#### Scenario: 支线正在运行
- **WHEN** 基线 READY、没有当前有效的活动 AI 迁移、当前报告已就绪且支线分析或前置 x86 构建处于排队或运行状态
- **THEN** 推荐 SHALL 为 report，匹配当前输入的支线运行状态 SHALL 在其节点与任务中保留；历史输入上的运行 SHALL 保留于任务事实，不抢占当前节点

#### Scenario: 项目尚无有效源码
- **WHEN** 项目基础配置有效但尚无活动源码、工作区尚未初始化或当前源码导入仍在执行
- **THEN** 推荐 SHALL 为 assets，不因环境缺失或支线任务抢占

#### Scenario: 已有源码但尚无报告输入
- **WHEN** 项目基础配置和活动源码有效、基线 READY、没有当前有效的活动 AI 迁移且不存在满足报告生成条件的有效输入
- **THEN** 推荐 SHALL 为 kb，并保留其实际可执行、运行或阻塞事实
- **AND** MUST NOT 绕过扫描自身语言、工具或配置校验，不新增 x86 硬前置

#### Scenario: 修复提交等待基线确认
- **WHEN** 项目基础配置有效且登记的项目 head 与 baseline 不同，或工作区为 RECOVERY_REQUIRED，即使仍有可读报告和运行中支线
- **THEN** 推荐 SHALL 为 assets，返回对应源码动作和双语原因；只有实际不同的已发布提交才表达待确认基线，EDITING/RECOVERY_REQUIRED 中 canConfirmBaseline SHALL 为 false，恢复导航 MUST NOT 伪装成确认新基线，四类扫描与报告的 canStart SHALL 与统一门禁一致，节点 SHALL 根据当前有效性投影，不保留旧 DONE 冒充当前完成
- **AND** MUST NOT 伪造任务失败、构建成功、清单确认或新增 SKIPPED，后续构建验证和测试顺序不变

#### Scenario: 迁移尚未领取编辑租约
- **WHEN** 基线 READY 且匹配当前源码、基线及报告投影身份的迁移任务为 PENDING、QUEUED 或 RUNNING
- **THEN** SHALL 推荐 ai-migration，保留原节点有效事实，不要求尚未创建的编辑会话
- **AND** MUST NOT 因报告未确认或支线运行改推 report/assets，同一迁移仍受现有重复执行限制

#### Scenario: 当前迁移编辑但尚未发布
- **WHEN** 工作区 EDITING、登记 head 等于 baseline，且当前迁移持有经验证的有效自身会话
- **THEN** SHALL 推荐 ai-migration，保留当前基线有效结果并禁用冲突新动作
- **AND** hasPendingBaseline 和 canConfirmBaseline SHALL 为 false，不提示确认不存在的新版本

#### Scenario: 无活动迁移的纯编辑占用
- **WHEN** 工作区 EDITING、head 等于 baseline，但会话为人工编辑或原任务已终态/身份失效
- **THEN** SHALL 推荐 manual 作为修复查看入口并说明编辑或等待释放，不伪造 AI RUNNING
- **AND** SHALL 保留有效基线结果、禁止冲突动作，不推荐确认新基线

### Requirement: 主线优先级不得成为新的执行硬前置
系统 SHALL 保留知识库、内存序、浮点等分析的独立执行条件；依赖分析 SHALL 继续要求有效 x86 构建结果。报告就绪 SHALL 复用现有输入选择策略，不新增 KB、x86 或全部支线完成条件。

#### Scenario: KB 未执行但其他分析已提供有效输入
- **WHEN** KB 缺失、失败或运行中，另一个当前有效分析结果已使报告 readiness 满足
- **THEN** 推荐 SHALL 为 report，不推荐先完成 KB 或 x86

#### Scenario: 有效部分结果已发布
- **WHEN** PARTIAL 结果符合现有合法发布与报告纳入规则
- **THEN** 推荐 SHALL 以真实报告 readiness 为准，不因 PARTIAL 标签强制重扫

#### Scenario: 推荐不阻止独立执行
- **WHEN** 推荐为 report 或 manual，用户请求执行前置条件满足的独立分析或构建验证
- **THEN** 后端 SHALL 继续执行其原有权限及 readiness 校验，不新增 recommendedStageId 必须等于请求阶段的限制

### Requirement: 报告生成事实与人工复核和清单确认必须分别表达
overview SHALL 提供当前报告复核摘要并复用当前清单资格判断。报告生成 DONE MUST NOT 等价于人工复核、清单确认或修复完成。以下报告/清单推荐场景 SHALL 在不存在优先的当前有效活动 AI 迁移且无源码安全阻塞时适用；优先迁移不改变真实复核摘要。

#### Scenario: 待复核和首次未确认
- **WHEN** 当前有效报告生成成功且有待复核条目，或待复核为零但尚未手动确认
- **THEN** 推荐 SHALL 为 report，摘要 SHALL 分别表达 PENDING_REVIEW 或 UNCONFIRMED
- **AND** report 阶段 SHALL 保留真实生成完成状态，不自动提交清单

#### Scenario: 确认后再次编辑
- **WHEN** 人工编辑使旧确认不再匹配当前草稿
- **THEN** 推荐 SHALL 为 report，confirmationState SHALL 为 NEEDS_CONFIRMATION
- **AND** 即使仍有待复核项，摘要 SHALL 同时保留待复核计数与需重新确认的事实

#### Scenario: 有效非空确认清单
- **WHEN** 当前确认清单匹配源码、Context 和草稿版本且 itemCount 大于零
- **THEN** 推荐 SHALL 为 manual，不因支线未完成或独立构建成功推断人工修复已完成

#### Scenario: 有效空确认清单
- **WHEN** 当前确认清单有效且 itemCount 为零
- **THEN** 摘要 SHALL 为 CONFIRMED_EMPTY，推荐 SHALL 进入后续验证分流而非 manual
- **AND** 系统 MUST NOT 创建修复记录或把未执行的构建、测试标记成功

#### Scenario: 当前报告重新生成中
- **WHEN** 与当前输入身份匹配的报告任务排队或运行，已有旧报告可读
- **THEN** 推荐 SHALL 为 report，摘要 SHALL 为 GENERATING，旧报告和清单资格 SHALL 继续按既有发布与有效性规则处理
- **AND** 旧报告 DONE MUST NOT 掩盖当前生成任务

### Requirement: 推荐不得借用历史或不完整事实推进主线
系统 SHALL 使用当前源码、Context、报告发布状态、草稿和确认版本判断有效性；历史记录与当前推荐 SHALL 分离。缺失记录 SHALL 返回明确不可用摘要，不得使 overview 产生未处理异常。

#### Scenario: Context 改变
- **WHEN** 源码、语言、源架构或被纳入的分析输入改变使旧报告不再适用于当前 Context
- **THEN** 旧报告及确认 SHALL 不再推动 manual 或验证分流
- **AND** 当前输入满足报告生成时 SHALL 推荐 report，否则 SHALL 回到对应主线准备步骤

#### Scenario: 复核数据或确认记录缺失
- **WHEN** 报告存在但复核工作区缺失，或引用的确认记录无法解析
- **THEN** overview SHALL 返回 UNAVAILABLE 及不可用清单资格，不将未知条目数伪装为零
- **AND** 推荐 SHALL 指向 report 的恢复入口，历史读取契约 SHALL 保持不变

#### Scenario: 旧身份的生成任务仍在运行
- **WHEN** 活动生成任务的源码或 Context 与当前输入不匹配
- **THEN** 该任务 MUST NOT 使当前摘要成为 GENERATING 或抢占当前主线推荐

### Requirement: 后续验证推荐必须保持既有顺序和真实性
有效空清单后的推荐 SHALL 先处理构建验证，再处理对应成功构建验证的自动化测试；优化与归档 SHALL 继续遵守已有有效性与 readiness。没有可处理动作时 SHALL 返回 null，不无条件回退 archive。

#### Scenario: 构建验证尚未成功
- **WHEN** 当前空清单有效但缺少对应成功构建验证
- **THEN** 条件具备时 SHALL 推荐 build，必要环境缺失时 SHALL 推荐 env
- **AND** 缺少前置 x86 成功 MUST NOT 单独阻塞构建验证

#### Scenario: 构建成功但缺少匹配测试
- **WHEN** 当前构建验证有效成功而对应测试尚未成功
- **THEN** 推荐 SHALL 为 test，旧版本测试成功 SHALL 不得用于跳过

#### Scenario: 结束与不可执行终端步骤
- **WHEN** 当前后续步骤全部有效完成，或仅剩前置条件不满足且没有可处理入口的终端步骤
- **THEN** 推荐 SHALL 为 null，不把未满足条件的 archive 作为兜底

### Requirement: 推荐接口必须兼容现有阶段事实并提供明确联调依据
系统 SHALL 保留 stage ID、展示顺序、status 枚举、canStart、optional 和 currentFixList 的字段结构，继续提供 reportReview 摘要。status SHALL 表达当前输入下的阶段事实，历史任务成功 SHALL 在任务和历史详情中保留，不能覆盖源码门禁。对接文档 SHALL 要求消费服务端推荐，不以旧 KB/x86 覆盖规则重算，并明确源码状态原因与前端迁移合并展示的边界。

overview SHALL 新增 workflow.validationContext；原 currentContext 与源码工作区仍表达分析基线。当前输入对分析节点指分析基线，对 build/test/optimize 指修复验证身份，不能统一用 active revision 覆盖后续验证。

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

### Requirement: 实现必须通过可复现的单元测试和隔离验收
新增及受影响自有代码 SHALL 配备正常、边界和异常路径单元测试。整体及受影响模块的行和分支覆盖率 SHALL 各至少 90%，统计 SHALL 纳入未加载自有源码，JaCoCo 实际采集及报告缺失门禁 SHALL 被验证。

#### Scenario: 顺序无关与状态矩阵回归
- **WHEN** 执行本地 Docker 单元测试
- **THEN** SHALL 验证阶段排列变化、支线运行、报告各种复核状态、历史失效、权限和验证顺序，断言真实推荐与状态未被篡改

#### Scenario: 完整本地 Compose 验收
- **WHEN** 实现交付前进行验收
- **THEN** SHALL 在仓库根目录完整构建 Compose 并以一次 up -d --wait 启动全部默认服务，使用独立容器、网络、数据卷和测试账号
- **AND** SHALL 保存实际命令、健康状态、日志、代表业务结果和覆盖率报告，不连接已有部署数据或真实 SSH 环境

### Requirement: 当前源码状态必须一致投影到受影响节点
后端 SHALL 在同一事实快照内计算 assets、kb、rv-dependency-analysis、memory-order-analysis、floating-point-analysis、report、ai-migration 和 manual 的状态、执行资格、原因码和中英文说明，保留现有阶段 ID 与状态枚举。原任务和历史产物 SHALL 不被派生状态更新改写。

本要求对基线门禁的覆盖 SHALL 限于源码、分析、报告和修复输入节点；build/test/optimize SHALL 单独按 validationContext 投影。BASELINE_PENDING 的完整修复可验证，导入或不完整发布不可验证；编辑/恢复可以禁止新验证，但不得把原有真实验证结果改为任务失败。

#### Scenario: 新提交待确认
- **WHEN** 新 Git/压缩包导入、AI 或人工修复发布使工作区进入 BASELINE_PENDING
- **THEN** assets 和四类分析、report、ai-migration、manual SHALL 为 PENDING，源码相关原因 SHALL 为 SOURCE_BASELINE_PENDING；分析、报告及新修复 canStart SHALL 为 false
- **AND** assets SHALL 提示确认基线，确认资格由 canConfirmBaseline 表达；不存在自动确认、新扫描或伪造失败
- **AND** 当前不可用的分析字段 analysisStatus/analysisComplete SHALL 为 null，旧结果详情完整性原值保留

#### Scenario: 无新提交的编辑占用
- **WHEN** 工作区 EDITING、已登记 head 等于 baseline 且基线身份可信
- **THEN** assets SHALL 保留 DONE；四类分析和报告 SHALL 保留各域当前有效状态、analysisStatus/analysisComplete、reportReview 和 currentFixList 的真实资格，不能仅因编辑占用重置
- **AND** 新扫描、报告及冲突修复 canStart SHALL 为 false，返回 SOURCE_WORKSPACE_EDITING 及中英说明；assets 不提示确认新基线
- **AND** 只有经固定输入及有效自身会话验证的 AI 迁移可为 RUNNING；缺失或失效结果 MUST NOT 由历史成功补齐

#### Scenario: 已有候选提交上继续编辑
- **WHEN** 工作区 EDITING 且登记 head 已不同于 baseline
- **THEN** SHALL 保留 hasPendingBaseline=true 和既有候选门禁，不恢复旧结果为当前完成
- **AND** SHALL 推荐 assets，但 canConfirmBaseline=false，说明先结束编辑再确认；放弃本次编辑不得删除此前候选

#### Scenario: 工作区需要恢复
- **WHEN** 工作区 RECOVERY_REQUIRED
- **THEN** assets SHALL 为 BLOCKED；受影响分析、报告及新修复 SHALL 为 PENDING 且不可开始，返回 SOURCE_WORKSPACE_RECOVERY_REQUIRED，禁止确认
- **AND** hasPendingBaseline SHALL 依据持久 head/base 比较，不能因恢复状态凭空产生候选或吞掉已登记提交

#### Scenario: 尚未初始化与导入运行
- **WHEN** 受管理工作区未初始化
- **THEN** 依赖分析基线的下游节点 SHALL 为 PENDING 且不可开始，提示 SOURCE_WORKSPACE_UNINITIALIZED；assets SHALL 为 PENDING，匹配当前导入的真实活动任务可使 assets 为 RUNNING
- **AND** 旧导入成功或历史 active revision MUST NOT 使未初始化节点为 DONE

#### Scenario: 历史运行仍在收尾
- **WHEN** 源码已产生待确认提交或当前输入已被替换，而旧任务仍在运行或已成功/失败
- **THEN** 节点 SHALL 按当前资格投影，recentTasks、任务详情、历史报告与修复 diff SHALL 保留真实原始事实，不取消、重投或改写任务

### Requirement: 基线确认后必须重新判定各域有效性
后端 SHALL 在确认后的源码 revision、提交和域 Context 下查询当前结果，并复用各域 readiness/latest 资格；不得依据同项目存在旧成功结果判定 DONE，也不得为当前缺少输入返回异常 500。

确认与当前验证目标相同的修复提交 SHALL 保持该验证 sourceIdentity 和匹配的构建/测试/比较有效，不因 baselineGeneration 变化判陈旧；分析域继续原刷新规则。不同实际 revision 或环境变化才按各域身份失效。

#### Scenario: 确认新基线但尚未重新分析
- **WHEN** baseline 切换到最新 head 且没有匹配的新分析结果
- **THEN** assets SHALL 为 DONE；四类分析 SHALL 不再沿用旧 DONE，KB/内存序/浮点按各自条件可开始，依赖分析仍要求有效 x86 结果；报告 SHALL 按当前有效来源判断资格

#### Scenario: 合法部分结果与非KB来源
- **WHEN** 基线 READY 且任一受支持来源发布当前合法结果，包括允许纳入的 PARTIAL
- **THEN** 报告 SHALL 按既有策略就绪，不能新增 KB、x86 或全部分析完成前置；原证据缺口和完整性 SHALL 保留

#### Scenario: 当前报告与清单失效
- **WHEN** 新提交待确认、新基线、恢复阻塞或真实 Context 变化使旧报告不再适用当前流程（不包括 head 等于 baseline 的纯编辑占用）
- **THEN** report SHALL 不因旧成功而 DONE，reportReview SHALL 不返回旧 CURRENT 摘要，currentFixList.available SHALL 为 false 并表达既有失效原因；固定历史报告和清单审计 SHALL 可读

#### Scenario: 当前报告仍有效
- **WHEN** 基线 READY，或无待确认提交的 EDITING，且当前报告输入有效
- **THEN** 报告生成完成、待复核、未确认、需重新确认、有效非空与空确认清单 SHALL 继续分别表达，不因本次状态修复自动确认或要求 AI 迁移使用确认清单

#### Scenario: 放弃编辑或无源码变化
- **WHEN** 编辑被放弃或有效操作未产生源码变更
- **THEN** SHALL 根据实际工作区和各域既有有效性规则重新计算，不制造候选提交或强制重扫，不无条件恢复历史 DONE

#### Scenario: 无源码变化但第五来源改变报告输入
- **WHEN** NO_CHANGES 未产生新提交，但合法迁移结果成为第五类报告来源并改变当前 Context
- **THEN** SHALL 按既有策略重新判定报告和确认资格，不强行保留旧 DONE/当前清单，不要求确认新源码基线
- **AND** MUST NOT 因此次报告失效伪造扫描失败或强制重新扫描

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

### Requirement: 执行阻塞与结果有效性必须跨读取接口分离
后端 SHALL 统一 overview、四类分析与报告既有 readiness/latest 的输入身份与有效性语义。纯编辑占用 SHALL 限制新执行，不清空仍匹配已确认基线和 Context 的结果、完整性及复核摘要。推荐不是执行授权，currentFixList.available 不是修复启动许可；真正失效的数据 SHALL 继续返回既有失效语义。

#### Scenario: 同基线编辑时读取
- **WHEN** 有权限用户读取无新提交的 EDITING 项目 overview、readiness 和 latest
- **THEN** 三者 SHALL 一致表达当前结果仍有效而新执行受阻，报告已确认/待复核等原事实保留
- **AND** 不能仅以 canStart=false 将 CURRENT 变 STALE 或返回 REPORT_CONTEXT_CHANGED

#### Scenario: 绕过页面直接发起任务
- **WHEN** EDITING 期间直接请求新扫描、报告或冲突修复，包含显式旧 revision 的请求
- **THEN** SHALL 按现有服务端门禁拒绝，不产生额外任务或绕过 Worker/发布身份校验
- **AND** 查询不得写状态、触发 Agent、清理租约或发布恢复

#### Scenario: 任务已终态但租约未释放
- **WHEN** 发布前失败或取消的任务已终态、head 等于 baseline、编辑会话暂未清理
- **THEN** SHALL 保留基线结果与临时执行阻塞，说明会话待释放，不展示 AI 正在执行或待确认新基线
- **AND** 清理后 SHALL 按现有有效性重新推荐，不无条件改推源码管理

#### Scenario: 非触发者与权限隔离
- **WHEN** 其他有项目权限的用户查询同一编辑项目，或无权限账号请求读取
- **THEN** 有权限用户 SHALL 看到同一真实导航和运行事实，新建资格继续按其个人配置判断；无权限账号 SHALL 被拒绝
- **AND** MUST NOT 用仅触发者可见的 session 字段决定是否存在有效迁移，亦不得泄露隐藏会话/凭据

#### Scenario: 一致性与查询成本
- **WHEN** 并发发布/释放/确认或查询至少 800 复核项的大报告项目
- **THEN** 单个响应 SHALL 是完整旧快照或完整新快照，仅查询有界身份和摘要，不加载报告全文、完整条目或 diff
- **AND** 验收 SHALL 保存查询数量和耗时，沿用已有大快照性能约束

### Requirement: 工作流必须分别投影分析与修复验证上下文
overview SHALL 保留分析 currentContext 与 sourceWorkspace，提供独立 workflow.validationContext。build、test 和 optimize SHALL 按验证身份判定状态、canStart 及原因；KB、专项、报告及迁移输入 SHALL 保持既有基线语义。

#### Scenario: 推荐基线确认但允许验证候选
- **WHEN** 存在完整发布但尚未确认的修复 B
- **THEN** SHALL 可继续推荐 assets，同时 build 在环境满足时可执行并说明验证 B；不得把基线待确认作为后续构建硬阻塞
- **AND** 扫描与报告不能因为 B 可验证而解除基线门禁

#### Scenario: 验证已成功但源码更新
- **WHEN** B 的构建/测试成功后又发布 C
- **THEN** build/test/optimize SHALL 按 C 的真实结果计算，不能借 B 显示 DONE；历史记录继续可读

#### Scenario: 编辑期间与恢复
- **WHEN** EDITING 或 RECOVERY_REQUIRED
- **THEN** SHALL 分离已有结果有效性与新建动作资格，不能把租约当新提交；未闭合发布禁止新建验证并给出双语原因

#### Scenario: 未确认修复完成验证
- **WHEN** B 的完整验证链已通过但分析基线尚未确认 B
- **THEN** SHALL 保留真实验证成功并继续提示确认基线，不自动确认、归档或把旧基线归档当 B 的归档
