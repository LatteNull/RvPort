## REMOVED Requirements

### Requirement: 详情操作符合当前与历史上下文

**Reason**: 旧的来源节点级报告确认或本地配置预览已由服务端报告复核契约替代。

**Migration**: 改用报告草稿复核与个人阶段绑定。

## ADDED Requirements

### Requirement: Finding 来源详情与报告复核分离

知识库 Finding 详情 SHALL 展示扫描证据和历史来源事实；报告条目的纳入、排除和恢复 SHALL 在结果评估草稿中操作。当前来源详情可提供结果评估入口，历史来源详情保持只读。

#### Scenario: 查看当前 Finding

- **WHEN** 用户查看当前扫描的 Finding
- **THEN** 前端 SHALL 提供结果评估复核入口，不调用已退役的 migration-input 导入或状态更新接口。

#### Scenario: 查看历史 Finding

- **WHEN** 用户查看历史扫描的 Finding
- **THEN** 前端 SHALL 保留证据阅读能力，不将来源记录的旧状态呈现为当前报告草稿的处置结果。
