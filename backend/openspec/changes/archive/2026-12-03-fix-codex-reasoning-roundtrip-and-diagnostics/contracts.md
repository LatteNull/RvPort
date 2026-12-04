# 后端诊断与联调契约

## 范围

复用现有报告详情/复核摘要、任务详情、任务日志内容/下载及项目 SSE，不新增 API，不要求本轮前端修改。旧诊断记录不做推断补写。以下是数据契约示例，不是真实任务的回填结果。

```json
{
  "schemaVersion": "report-ai-execution-diagnostic.v1",
  "agentType": "CODEX",
  "route": "OPENCODEX",
  "phase": "REQUEST_ADMISSION",
  "component": "BRIDGE_ADMISSION",
  "category": "INVALID_REQUEST",
  "errorCode": "REPORT_AI_BRIDGE_REQUEST_INVALID",
  "reasonCode": "ENCRYPTED_INPUT_UNSUPPORTED",
  "signalSource": "CONTROL_CHANNEL",
  "retryable": false,
  "message": "Agent 请求未通过桥接准入校验，请检查运行时兼容性",
  "messageEn": "Agent request rejected by bridge admission; check runtime compatibility"
}
```

实现仍须同时提供实际 task/report/attempt、diagnosticId、固定计划/配置摘要、batchIndex/batchNumber/totalBatches、已验证数量、退出码及来源、耗时、清理、采集元数据和预算；示例只展示本次分类相关字段，不允许据示例填造缺失事实。`reasonCode` 为可选新增字段；`observedSignal` 保留受控事件标识，不放入自由文本。

## 原因及重试

| reasonCode | 中文说明语义 | 英文说明语义 | 自动重试 |
|---|---|---|---|
| ENCRYPTED_INPUT_UNSUPPORTED | 不支持该推理回传格式 | Unsupported reasoning replay format | 否 |
| REASONING_ENVELOPE_INVALID | 推理回传结构无效 | Invalid reasoning envelope | 否 |
| REASONING_LIMIT | 推理回传超过资源限额 | Reasoning replay exceeds resource limits | 否 |
| REASONING_ITEM_INVALID / REASONING_ENVELOPE_UNSUPPORTED | 推理条目无效或回传格式不受支持 | Invalid reasoning item or unsupported envelope | 否 |
| INPUT_TYPE_UNSUPPORTED / CAPABILITY_UNSUPPORTED | 请求包含不支持能力 | Unsupported request capability | 否 |
| TOOL_REFERENCE_INVALID / TOOL_RESULT_MISSING | 工具调用或结果关联无效 | Invalid or missing tool result association | 否 |
| BODY_LIMIT / BODY_INVALID / BODY_INCOMPLETE | 请求体超限、无效或不完整 | Oversized, invalid or incomplete request body | 否 |
| 其他既有 guard 白名单拒绝原因 | 使用对应固定双语模板 | Use the corresponding fixed bilingual template | 否 |
| 缺少可信原因 | 原有 UNKNOWN 说明 | Existing UNKNOWN explanation | 按现有次数/时间预算 |

实施须枚举所有实际发出的 guard 原因并测试映射完整性；不接受任意字符串作为白名单原因。认证、路由或模型锁定违规保持拦截；模型锁定拒绝可通过可信准入事件分类，未认证请求及非批准路由不写可信事件，不能从其回显推断上游模型认证失败。模板不得包含模型 reasoning 正文、命令、源码、真实 URL、密钥、token 或敏感路径。

实际可信准入原因全集（Python/Java 一致）：

```text
MODEL_NOT_ALLOWED CAPABILITY_UNSUPPORTED INSTRUCTIONS_INVALID SERVICE_TIER_UNSUPPORTED
REASONING_UNSUPPORTED INCLUDE_UNSUPPORTED TOOLS_INVALID TOOL_UNSUPPORTED TOOL_INVALID TOOL_DUPLICATE
TOOL_SCHEMA_INVALID CUSTOM_TOOL_UNSUPPORTED GRAMMAR_UNSUPPORTED TOOL_CHOICE_INVALID INPUT_INVALID
ENCRYPTED_INPUT_UNSUPPORTED TOOL_REFERENCE_INVALID TOOL_ARGUMENT_INVALID TOOL_RESULT_MISSING ROLE_INVALID
INPUT_TYPE_UNSUPPORTED CONTENT_UNSUPPORTED REASONING_ITEM_INVALID REASONING_ENVELOPE_INVALID
REASONING_ENVELOPE_UNSUPPORTED REASONING_LIMIT BODY_INVALID BODY_LIMIT BODY_INCOMPLETE
```

内部 HTTP 保留 `error.code=REQUEST_INVALID`，附 `reasonCode`、固定 `message` / `message_zh`；请求体大小错误保持 413。错误认证和非批准路由分别保持 401/404，未认证请求不产生可信准入事件；不得根据 HTTP/stderr 回显推断上游认证失败。Java 仅接受私有控制通道的版本 1、组件 BRIDGE_ADMISSION、上述原因和 400/413 状态；其他内容归 UNKNOWN。控制记录单条 1 KiB、总计 16 KiB，首个有效原因固定。原 supervisor/沙箱信号继续兼容；混入损坏内容时不建立确定性失败分类。

## 推理输入边界

- 仅 CODEX/OPENCODEX CHAT，固定 CLI/第三方版本经安装 manifest 校验。
- reasoning item、`ocxr1` envelope 的支持字段按设计中的版本矩阵校验，验证后原始 bytes 转发。
- 当前开放 envelope 恰为 `{"txt":"..."}`，允许空字符串。`summary` 为 summary_text/text 数组，`content` 为 reasoning_text/text 数组或固定 Codex 实际产生的 null；可选 id 非空，status 仅 in_progress/completed/incomplete。没有 envelope 的纯文本 reasoning，以及 sig/red/upd/krc/nat 未开放。
- 受管第三方 provider 设置 `preserveReasoningContentModels=[当前模型]` 和 `requiresReasoningPlaceholderModels=[]`，由 OpenCodex 保留已收到的推理文本；没有推理时不补造占位文本。
- 整个请求最多 2 MiB；单 envelope 编码最多 2 MiB、解码最多 1.5 MiB；最多 8 层、256 个 reasoning item。值按字节/明确计数，不按 Python 字符长度替代 UTF-8 字节数。
- 原生密文、未知 envelope 版本/字段、错误 base64/UTF-8/JSON、重复键、未知工具关联、超限输入继续拒绝。
- 不向前端返回推理正文，也不将 reasoning 计为新增复核项、证据或用户可见结论。

## 联调矩阵

合法文本 → 成功；合法 reasoning + 实际工具闭环 → 完整报告；非法 reasoning → 明确原因且无自动重试；中间批次临时失败 → 保留真实 attempt 和检查点，预算内恢复；失败未完成 → 无新报告发布、不填充证据不足；历史成功及 STANDARD → 仍可读；跨用户日志/SSE/详情 → 既有权限拒绝；未知可信控制格式 → 不误报确定性分类。

前端可继续使用既有任务 message 和 report diagnostics 展示。不能把 `reasonCode` 缺失视为成功，不能把 UNKNOWN 反推为超时，也不需要新增“跳过 AI 错误”操作。
