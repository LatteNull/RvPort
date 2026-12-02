## REMOVED Requirements

### Requirement: 结果评估与迁移修复配置预览

**Reason**: 旧的来源节点级报告确认或本地配置预览已由服务端报告复核契约替代。

**Migration**: 改用报告草稿复核与个人阶段绑定。

## ADDED Requirements

### Requirement: 结果评估个人模型绑定

模型配置中心 SHALL 将结果评估 AI 复核作为真实的个人阶段绑定，读取和保存 `REPORT_AI_REVIEW`，并与测试结果比较阶段使用一致的绑定交互；迁移修复的后续配置仍按其自身契约展示。

#### Scenario: 保存结果评估模型

- **WHEN** 用户为结果评估选择可用的个人模型并保存
- **THEN** 前端 SHALL 提交 `REPORT_AI_REVIEW` 阶段绑定，重新读取服务端配置，并由报告 readiness 判断 AI 模式是否可用。

#### Scenario: 未配置结果评估模型

- **WHEN** 服务端未返回有效的 `REPORT_AI_REVIEW` 绑定
- **THEN** 前端 SHALL 展示未配置状态，标准报告生成仍以报告专用 readiness 为准。
