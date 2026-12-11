## MODIFIED Requirements

### Requirement: 优化轮次必须按源码版本落库
系统 SHALL 使用优化轮次记录表达项目多轮优化边界，每个优化轮次 SHALL 绑定一个项目和一个源码版本。

完整发布但未确认的修复源码 SHALL 在首次接受 BOTH 构建的写事务中创建或复用所属 revision 轮次；后续确认同 revision 继续复用，读取不得创建轮次。

#### Scenario: 首次源码版本创建优化轮次
- **WHEN** 项目首次成功激活源码版本
- **THEN** 后端 SHALL 创建该项目的第一个优化轮次
- **AND** 该轮次 SHALL 绑定当前源码版本
- **AND** `cycleNumber` SHALL 为 1

#### Scenario: 新源码版本创建下一轮
- **WHEN** 项目激活新的源码版本
- **THEN** 后端 SHALL 为该源码版本创建或复用优化轮次
- **AND** 新轮次的 `cycleNumber` SHALL 为该项目已有最大轮次号加 1
- **AND** 后端 MUST NOT 将上一源码版本的迁移输入复制到新轮次

#### Scenario: 同一源码版本不重复创建轮次
- **WHEN** 同一项目同一源码版本已经存在优化轮次
- **THEN** 后端 SHALL 复用已有优化轮次
- **AND** 后端 MUST NOT 创建重复记录

### Requirement: 优化轮次只做数据聚合展示
优化轮次运行时 SHALL 聚合前序节点事实并计算当前验证链是否满足，MUST NOT 将验证链满足等同于业务优化收敛，也 MUST NOT 自动触发下游任务。

验证上下文与分析基线不同时 SHALL 分别表达来源；旧基线报告和确认清单不得伪装为候选当前报告。候选没有对应报告时保留空值和来源事实，不复制旧输入。

#### Scenario: 聚合当前轮次结果
- **WHEN** 用户查询当前优化概览
- **THEN** 后端 SHALL 返回当前 validationContext 源码版本对应的优化轮次
- **AND** 响应 SHALL 聚合该轮次相关迁移输入、报告、复检、源码部署、构建、测试和测试结果比较摘要
- **AND** 构建、测试和比较的当前有效摘要 SHALL 基于同一 Context 和关联链计算，并区分原始历史事实
- **AND** 响应 MUST NOT 返回完整日志、完整报告正文、完整 agent 输入、明文凭据或服务器真实路径

#### Scenario: 不做自动决策
- **WHEN** 构建、测试或测试比较结果显示失败或高风险
- **THEN** 优化轮次 API SHALL 保留原始事实摘要供历史审计，同时返回当前验证链的未满足原因
- **AND** 后端 MUST NOT 在优化轮次生命周期中写入 `PASSED`、`FAILED`、`CONVERGED` 或等效决策结论
- **AND** 后端 MUST NOT 自动创建修复、复检、构建或测试任务

#### Scenario: 子节点尚未运行
- **WHEN** 当前轮次尚未产生报告、复检、构建、测试或测试比较记录
- **THEN** 后端 SHALL 在对应摘要中返回空状态或 `null`
- **AND** 后端 MUST NOT 因缺少子节点数据导致概览查询失败
- **AND** 后端 MUST NOT 仅凭轮次存在认定优化闭环完成

### Requirement: 优化闭环必须提供 latest
优化闭环领域 SHALL 提供当前 Context 下的 latest 接口，用于展示当前优化轮次、有效验证事实和后续动作摘要。轮次的新鲜度 SHALL 表达源码归属，子执行有效性 SHALL 单独表达，`CURRENT` MUST NOT 表示验证已经完成。

领域 context SHALL 使用验证目标并额外返回 analysisContext、validationContext。新候选尚无轮次时 SHALL 返回 EMPTY 和目标上下文，不能将旧基线轮次标为 CURRENT。

#### Scenario: 查询优化闭环 latest
- **WHEN** 已登录用户调用 `GET /api/projects/{projectId}/optimization-cycles/latest`
- **THEN** 后端 SHALL 返回统一 latest 外壳
- **AND** `result` SHALL 包含当前 validationContext 源码版本下最新优化轮次、各节点结果聚合、验证事实和 `nextAction`
- **AND** 优化轮次没有独立执行任务时 `execution` SHALL 为 `null`
- **AND** 当前轮次未完成构建或测试时 SHALL 仍可为 `CURRENT`，但 MUST NOT 推荐归档

#### Scenario: 优化闭环 latest 识别旧源码
- **WHEN** 只有旧源码版本的优化轮次存在
- **THEN** 后端 MUST NOT 将该结果标记为 `CURRENT`
- **AND** latest SHALL 返回 `freshness=STALE` 并保留历史轮次只读事实
- **AND** 历史结果 MUST NOT 驱动当前 workflow 完成或当前归档建议

#### Scenario: 无验证目标时读取历史
- **WHEN** 项目没有可用验证目标但存在历史轮次
- **THEN** latest SHALL 显式进入历史查询并返回 `STALE`
- **AND** 后端 MUST NOT 因源码参数为空而省略当前查询过滤并返回 `CURRENT`

#### Scenario: 没有任何轮次
- **WHEN** 当前和历史均不存在优化轮次
- **THEN** latest SHALL 返回 `EMPTY`，且 `result` 和 `execution` 均为 `null`
- **AND** 接口 MUST NOT 以 404 表示结果尚未产生

#### Scenario: 同源码环境变更
- **WHEN** 当前源码轮次存在但环境 ID 或配置版本发生变化
- **THEN** latest 的轮次归属 SHALL 保持 `CURRENT`
- **AND** 旧环境的构建及其下游测试和比较 SHALL 被判定为当前不可复用
- **AND** 当前有效摘要 MUST NOT 展示旧验证链为已通过

### Requirement: 优化闭环完成必须由完整当前验证链证明
系统 SHALL 仅在当前 validationContext 源码身份和环境的双端 `BOTH` 构建、绑定这些构建的同批次双端测试均成功，且精确绑定这两条测试的比较执行成功并得出 `EQUIVALENT` 时将优化闭环标为 `DONE`。

修复候选验证完成不等于分析基线已确认或已有报告有效，MUST NOT 自动确认或归档。所选链 SHALL 排除 HISTORY 和身份未验证旧运行，且按 sourceIdentity/buildBatch/精确部署与测试引用一致判断。

#### Scenario: 上传源码后轮次已经存在
- **WHEN** 环境和源码已准备且轮次已创建，但未完成当前双端构建
- **THEN** 优化闭环 SHALL 为 `PENDING`
- **AND** 轮次 ACTIVE 状态、报告存在或零 Finding 均 MUST NOT 使其变为 `DONE`

#### Scenario: 单侧成功不能完成闭环
- **WHEN** 仅有 SOURCE_ONLY 成功构建、BOTH 单侧成功构建或同批次单侧成功测试
- **THEN** 对应双端阶段 SHALL 未满足
- **AND** 优化闭环 MUST NOT 为 `DONE`，当前摘要 MUST NOT 把该双端阶段标为 `SUCCEEDED`

#### Scenario: 全部当前证据通过
- **WHEN** 两侧选中 BOTH 构建成功，两侧测试正确关联各自构建且属于同一批次并成功，精确输入比较成功且为 EQUIVALENT
- **THEN** 优化闭环 SHALL 为 `DONE`
- **AND** 当前兼容摘要 SHALL 满足已有前端的构建成功、测试成功、比较 EQUIVALENT 判定，后续动作在基线已确认时为既有归档入口，基线未确认时为 assets 确认入口
- **AND** 后端 MUST NOT 因该读取写入收敛结论或改变轮次生命周期

#### Scenario: 比较尚未完成或不通过
- **WHEN** 双端测试通过但精确输入的比较缺失、活动、失败、不可用或没有 EQUIVALENT 结论
- **THEN** 缺失比较 SHALL 映射为 `PENDING`，排队或运行 SHALL 映射为 `RUNNING`
- **AND** 失败、不可用、无结论及 DIFFERENT_ACCEPTABLE、DIFFERENT_BLOCKING、INCONCLUSIVE SHALL 映射为 `BLOCKED`
- **AND** 后端 MUST NOT 推荐当前归档

#### Scenario: 前序尚未满足
- **WHEN** 当前验证链中构建或测试仍缺失、失效或活动，或已失败、取消、超时
- **THEN** 优化闭环 SHALL 以前序最早未满足环节为原因，缺失、失效或活动映射为 `PENDING`，失败终态映射为 `BLOCKED`
- **AND** 后续历史成功比较 MUST NOT 覆盖前序状态

### Requirement: 有效验证记录必须按关联和活动优先规则选择
后端 SHALL 使用统一的确定性选择规则，校验项目、源码、环境 ID/配置版本、构建范围、构建引用、测试批次与角色、比较两侧测试引用；MUST NOT 通过先筛选成功记录或跨批次拼接制造完整验证链。

关联校验 SHALL 额外包含验证 sourceIdentity、模式、双端 buildBatch 和实际部署归属；同 revision 但不同构建产物不能拼成当前成功链。

#### Scenario: 活动执行优先
- **WHEN** 同一当前候选范围内同时存在活动执行和历史终态
- **THEN** 后端 SHALL 优先选择最近创建的活动执行，无活动时才选择最近创建的终态，并以稳定 ID 打破同时间排序并列
- **AND** 测试排序 SHALL 使用任务创建时间，MUST NOT 因排队测试 startedAt 为空而漏选

#### Scenario: 新批次不完整或失败
- **WHEN** 当前源码环境下已有旧成功批次，随后出现新候选批次但仅一侧存在或一侧失败
- **THEN** 后端 SHALL 先选择候选批次再判断完整性和构建引用
- **AND** 后端 MUST NOT 回退旧完整成功批次，也 MUST NOT 拼接旧批次另一侧补齐

#### Scenario: 构建引用不匹配
- **WHEN** 测试所属源码环境匹配，但 buildRunId 不等于该侧当前选中构建
- **THEN** 该测试及其比较 SHALL 不得作为当前通过证据
- **AND** 新候选的引用错误 MUST NOT 触发回退更早成功测试

#### Scenario: 比较仅一侧匹配
- **WHEN** 比较只有一侧源码或测试 ID 匹配，或批次、项目、角色、环境不一致
- **THEN** 后端 MUST NOT 将该比较纳入当前有效摘要
- **AND** 后端 MUST 校验两侧输入，MUST NOT 使用任意一侧源码匹配作为充分条件

#### Scenario: 失败比较遗留成功结论
- **WHEN** 选中比较执行未成功但其历史字段仍保留 EQUIVALENT
- **THEN** 后端 MUST NOT 将该 overallStatus 暴露为当前兼容摘要的通过证据
- **AND** 原始字段 SHALL 在历史事实或比较详情中保留，数据库记录 MUST NOT 因读取被改写

## ADDED Requirements

### Requirement: 修复验证聚合必须保持发布与构建产物关联
优化验证链 SHALL 使用统一 validationContext，并校验模式、sourceIdentity、buildBatch、部署、测试批次和精确比较引用。仅相同源码或相同 tree 不足以复用其他发布或构建的成功结果。

#### Scenario: 候选尚未有轮次
- **WHEN** 当前修复候选 B 尚未触发构建
- **THEN** latest SHALL 返回 EMPTY 或明确空的候选结果并携带 B 上下文，不创建轮次、不把基线 A 轮次当当前

#### Scenario: 基线确认不重复创建
- **WHEN** B 已通过构建写事务建立轮次，随后确认 B
- **THEN** SHALL 复用同 revision 轮次和验证身份，不重复计数、不重写旧报告或迁移输入

#### Scenario: 历史或不同构建混合
- **WHEN** 候选验证聚合中存在 HISTORY 记录、混合 buildBatch 或错误测试引用
- **THEN** SHALL 判为不满足当前链，不能拼出 EQUIVALENT/DONE
