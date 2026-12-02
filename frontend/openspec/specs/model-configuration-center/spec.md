# model-configuration-center Specification

## Purpose

定义个人模型 Profile、Agent Runtime 兼容性测试，以及测试结果比较、结果评估和迁移修复的阶段配置展示。知识库扫描的 AI 补充建议已下线，不属于当前模型配置。

## Requirements

### Requirement: 个人模型配置与 Profile 管理

已登录用户 SHALL 从 `/settings/models` 管理自己的模型 Profile，支持创建、编辑、启用/停用、删除与连接测试。API key SHALL 不回显，编辑时留空表示保留已保存密钥。

#### Scenario: 维护模型配置

- **WHEN** 已登录用户提交合法 Profile
- **THEN** 页面 SHALL 保存配置并刷新相应列表，展示服务端返回的配置和测试状态
- **AND** 未登录用户 SHALL 被路由守卫阻止访问

### Requirement: 模型与 Agent 兼容性测试

Profile 测试 SHALL 允许选择已启用的 Agent Runtime，展示按 Agent 返回的兼容性和能力详情，而不是把一次测试等同于某个业务阶段的测试。

#### Scenario: 选择 Agent 发起测试

- **WHEN** 用户选择有效的 Agent 集合并确认测试
- **THEN** 页面 SHALL 向后端提交选中的 `agentRuntimeIds`，最多 10 个
- **AND** 页面 SHALL 展示测试状态、兼容性结果及按需查看的详情

### Requirement: 测试结果比较阶段绑定

页面 SHALL 为 `TEST_LOG_COMPARE` 维护服务端阶段绑定，根据后端返回的模型 Profile、Agent Runtime、Provider 连通性与 Agent 测试结果展示可用状态及原因。

#### Scenario: 保存测试结果比较绑定

- **WHEN** 用户选择模型 Profile 与 Agent Runtime 并保存
- **THEN** 页面 SHALL PATCH 对应阶段绑定并刷新状态
- **AND** 缺失、停用或不兼容的配置 SHALL 显示明确原因；空绑定 SHALL 提供“立即配置”操作

### Requirement: 结果评估个人模型绑定

模型配置中心 SHALL 将结果评估 AI 复核作为真实的个人阶段绑定，读取和保存 `REPORT_AI_REVIEW`，并与测试结果比较阶段使用一致的绑定交互；迁移修复的后续配置仍按其自身契约展示。

#### Scenario: 保存结果评估模型

- **WHEN** 用户为结果评估选择可用的个人模型并保存
- **THEN** 前端 SHALL 提交 `REPORT_AI_REVIEW` 阶段绑定，重新读取服务端配置，并由报告 readiness 判断 AI 模式是否可用。

#### Scenario: 未配置结果评估模型

- **WHEN** 服务端未返回有效的 `REPORT_AI_REVIEW` 绑定
- **THEN** 前端 SHALL 展示未配置状态，标准报告生成仍以报告专用 readiness 为准。
