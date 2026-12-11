## MODIFIED Requirements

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

## ADDED Requirements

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
