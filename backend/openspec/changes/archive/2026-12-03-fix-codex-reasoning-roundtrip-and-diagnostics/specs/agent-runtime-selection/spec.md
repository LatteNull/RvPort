## ADDED Requirements

### Requirement: 受管 OpenCodex 准入故障必须由独立控制事实分类
统一执行边界 SHALL 识别受管 guard 的版本化白名单事件，保留实际退出码、来源、耗时、采集和清理事实，并输出稳定原因和双语安全摘要；MUST NOT 从 stderr 的关键词或 Agent 回显决定可信原因。

#### Scenario: 确定性准入拒绝
- **WHEN** 有合法可信控制事件证明当前请求被 guard 拒绝
- **THEN** SHALL 分类为 BRIDGE_ADMISSION/INVALID_REQUEST，保留具体 reasonCode、OPENCODEX 路由和 REQUEST_ADMISSION 阶段，设置 retryable=false
- **AND** SHALL 将模型锁定、路由或本地 token 违规与上游认证错误区分，不把所有非零退出都映射为此分类

#### Scenario: 可信通道继承控制
- **WHEN** supervisor 启动受管 CHAT 监管层
- **THEN** SHALL 仅由后端明确选择该通道，向监管层传递受限写端，监管层以进程内回调接收 guard 白名单事件
- **AND** SHALL 验证 FD、路径、环境和后代继承边界，不把控制写端、状态路径或监管凭据交给 Codex/OpenCodex/工具；必要模型凭据沿用既有执行级代理配置，不扩大暴露范围；报告 Agent 保持既有降权及只读输入边界

#### Scenario: 伪造与畸形事件
- **WHEN** stdout/stderr/模型/源码回显合法诊断字样，或控制记录缺失、版本未知、畸形、截断、超限
- **THEN** SHALL 不从这些文本推断不可重试根因；无法确认时保留 UNKNOWN 和可观察执行事实
- **AND** SHALL 控制每条事件最多 1 KiB、每执行最多 16 KiB，固定主要原因且有界记录次要故障

#### Scenario: 跨出口安全摘要
- **WHEN** 生成公共诊断并写入日志、数据库、SSE 或下载
- **THEN** SHALL 先根据白名单模板构造双语说明，摘要最多 2048 UTF-8 bytes、单诊断最多 16 KiB，输出可选 reasonCode 并保留既有 v1 字段
- **AND** SHALL 不保存原始自由文本、密钥、授权头、推理内容、源码、真实 URL 或路径，历史缺失字段保持为空

#### Scenario: 共享边界回归
- **WHEN** 扩展 supervisor、进程结果或故障分类
- **THEN** SHALL 保持原生 Responses、DSH、OpenCode 和 probe 的路径、预算、取消及清理语义，取消/失去 attempt 不被转换为普通失败
- **AND** 已确认主要故障 SHALL 不被诊断/清理/落库次要异常覆盖，实际超时和清理事实仍可见
