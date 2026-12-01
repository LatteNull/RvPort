## MODIFIED Requirements

### Requirement: 专项分析使用真实数据

两项分析 SHALL 使用后端正式接口，不以示例数据填充空记录或请求失败。

#### Scenario: 真实接口已发布

- **WHEN** 用户查看任一专项分析
- **THEN** 页面 SHALL 使用 `memory-order-analysis` 或 `floating-point-analysis` 的正式阶段 ID 查询最新执行、readiness 和分页历史
- **AND** SHALL 将完整工具证据保留在详情中，后端未提供源码片段时明确提示缺失

#### Scenario: 结果纳入报告

- **WHEN** 用户查看当前源码的已发布 finding 或 source candidate
- **THEN** 前端 SHALL 保留来源类型、风险与证据，并提供结果评估复核入口
- **AND** SHALL NOT 调用已退役的 migration-input 写接口、自动确认候选或将旧源码结果加入当前报告

## ADDED Requirements

### Requirement: 专项分析来源详情与报告复核分离

专项分析 SHALL 保留风险、证据和完整性事实；报告纳入状态由结果评估草稿中的具体条目决定，来源阶段不直接修改报告输入。

#### Scenario: 从专项分析查看报告复核

- **WHEN** 用户在当前浮点或内存序分析中查看问题
- **THEN** 前端 SHALL 提供结果评估复核入口，不调用已退役的 migration-input 写接口。

#### Scenario: 浏览历史分析

- **WHEN** 用户查看历史分析的证据
- **THEN** 前端 SHALL 保持来源只读，不把历史候选自动纳入当前报告。
