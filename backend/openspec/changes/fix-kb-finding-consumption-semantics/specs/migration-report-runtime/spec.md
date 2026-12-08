## ADDED Requirements

### Requirement: KB 候选必须自动进入评估且只保留一处人工复核
报告 readiness、预览和生成 SHALL 自动使用当前有效 KB 来源的 CANDIDATES，不要求 KB 节点逐条纳入或确认。原始来源快照、候选与实际 AI 子集 SHALL 分别固定。SHALL 保留分析来源选择和普通/AI 模式，其他分析准入及第五类迁移来源规则不变。

#### Scenario: 不确定自动流转
- **WHEN** KB 结果包含 partial/unknown 且没有任何节点人工确认
- **THEN** SHALL 能进入报告候选和合格的 AI 复核，不新增确认任务或 KB 人工操作要求。

#### Scenario: 确定排除不重复打扰
- **WHEN** KB 已证明部分引用在当前适用配置不执行
- **THEN** SHALL 只在原始来源追溯中保留它们，不生成待复核项、不调用 Agent 复核它们，也不伪造人工 EXCLUDE 操作。

#### Scenario: 候选为空
- **WHEN** 唯一有效扫描的所有命中都为确定排除或纯提示
- **THEN** SHALL 允许普通报告、保留合法运行和原始计数、生成零问题草稿并允许手动确认空清单；不得将零候选说成已完成目标构建测试。

### Requirement: 候选资格版本必须参与固定输入与历史有效性
后端 SHALL 将资格策略版本纳入报告输入身份、selectionToken 和 manifest；创建与 Worker 重试使用同一固定集合。SHALL 保留既有幂等、并发和发布 Context 校验，不更改历史报告字节或人工审计。

#### Scenario: 排队和版本变化
- **WHEN** 报告任务排队后发布新扫描或升级资格策略
- **THEN** 原任务 SHALL 使用固定 manifest；新请求 SHALL 使用新 token，旧 token 拒绝且不新建任务，旧幂等键不得创建第二份报告；发布/current 判定遵守 Context 校验。

#### Scenario: 历史只读
- **WHEN** 新规则使旧报告不再作为当前评估输入
- **THEN** SHALL 保留历史读取、固定下载及修复 diff，不重算旧问题数、不删除原始证据，不新增迁移确认清单硬前置。

#### Scenario: 新报告消费一致
- **WHEN** 新报告发布、查看工作台或下载本次 HTML/JSON
- **THEN** SHALL 使用固定候选集合及明确分母，与预览计数、AI 子集和草稿初始化一致；下游沿用既有投影规则。
