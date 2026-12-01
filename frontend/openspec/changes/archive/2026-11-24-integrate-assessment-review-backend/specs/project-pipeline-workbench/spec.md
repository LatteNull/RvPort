## REMOVED Requirements

### Requirement: 迁移问题动作归属来源与会话

**Reason**: 旧的来源节点级报告确认或本地配置预览已由服务端报告复核契约替代。

**Migration**: 改用报告草稿复核与个人阶段绑定。

## ADDED Requirements

### Requirement: 报告处置归属草稿与会话

报告条目处置 SHALL 归属当前报告草稿、认证身份和版本；来源阶段仅展示事实与结果评估入口。写操作由结果评估工作台按 reportId、itemId、draftVersion 和幂等键提交。

#### Scenario: 从来源阶段进入复核

- **WHEN** 用户在知识库、依赖或专项分析中希望处理迁移问题
- **THEN** 工作台 SHALL 导航至结果评估阶段，不在来源节点调用已退役的 migration-input 写操作。

#### Scenario: 进入迁移修复

- **WHEN** 当前报告的确认清单可用且非空
- **THEN** 工作台 SHALL 允许进入迁移修复；未确认或确认空清单时 SHALL 明确显示相应状态。
