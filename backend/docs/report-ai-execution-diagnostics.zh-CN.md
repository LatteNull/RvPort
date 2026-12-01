# 报告 AI 执行失败诊断

本功能沿用报告生成、报告读取、任务日志和 SSE 接口，不修改请求格式或前端。诊断描述后端观察到的执行事实；没有可信信号时返回 `UNKNOWN`，不能把外部反馈的进度百分比当作批次或根因。

## 读取与身份

- 失败报告：`GET /api/reports/{reportId}` 的 `summary.diagnostics` 与 `review.aiSummary.diagnostics`。
- 历史列表：`GET /api/projects/{projectId}/reports/evaluation`，历史无诊断的报告保持缺省值。
- 任务状态及日志：既有 `/api/tasks/{taskId}`、`logs`、`log-increments`、`log-content`、`logs/{logId}/download`。SSE 仍通知状态或日志变化，前端按既有权限读取；不广播原始进程输出。
- `schemaVersion=report-ai-execution-diagnostic.v1`；`attemptId` 是 Worker 实际领取记录，与发布临时 nonce 分离。
- `batchIndex` 从 0 开始，`batchNumber` 从 1 开始；计划前身份字段可以为 null。`validatedItems/validatedBatches` 只统计已验证的结果。
- `planDigest/configurationDigest` 对应原有检查点身份；不会公开地址、型号之外的明文配置或密钥。

## 执行事实与安全边界

`exitCode` 是实际 supervisor 退出码，来源 `SUPERVISOR`；启动前失败为 null/`NOT_STARTED`，旧适配结果缺少观测值为 null/`UNKNOWN`。兼容结果中的 `-1` 不伪装为 CLI 真实退出。`budgetMs/executionMs/cleanupMs/totalMs` 来自同一次执行，未知时为 null。

stdout、stderr 独立保留 16 KiB 头部和 48 KiB 尾部，持续排空管道，片段总数最多 4096，合并显示副本最多 128 KiB。UTF-8 边界保持完整；计量为解码后有效 UTF-8 的字节，元数据不含原文。诊断只输出 `observedBytes/retainedBytes/droppedBytes/truncated/captureComplete`。

公开摘要由服务端双语白名单模板生成，原始 stderr、源码、提示词、上游响应正文、URL 和环境配置不进入报告诊断、任务日志或异常 cause。摘要小于 2048 UTF-8 字节，单个诊断小于 16 KiB。`secondaryFailures` 最多 4 项，溢出只记录计数。

私有控制通道只接受 supervisor/沙箱的固定启动、沙箱和清理信号，Agent 不继承该描述符。一般 stdout/stderr 中相同文本不具有控制效力。DSH 语义分类仅在实际可执行入口、安装清单和 lock 一致且版本为 `0.1.0-rc.8` 时使用其 headless 终态结构。输出截断、多终态前缀、未知版本、自由文本状态数字均不能确认模型故障类型。

本地复现了 DSH 启动缓存中的依赖链接被错误拒绝。后端仅允许 `.runtime/.dsh/profiles/node_modules` 下的链接指向 `/opt/rvport/agent-cli/node_modules` 内同名包，支持嵌套版本和未安装的可选依赖。沙箱不对目标执行 chown/chmod，也不授予写权限；输入、源码、输出及其他路径的链接仍拒绝。未修改第三方包或扩大模型访问范围。

## 分类、恢复与发布

| 分类 | 默认恢复策略 |
|---|---|
| CONFIGURATION、SANDBOX、AUTHENTICATION、INVALID_REQUEST | 不自动重试，检查个人配置或执行环境后重新发起 |
| RATE_LIMIT、SERVICE_UNAVAILABLE、NETWORK、TIMEOUT、PROCESS_IO、UNKNOWN | 在剩余 attempts 和持久累计预算内重试 |
| CLEANUP | 不自动重试，避免与未清理的旧进程重叠 |

`retryable` 只是故障分类，实际调度由 `REPORT_AI_RETRY_DECISION.retryScheduled` 表达。达到次数上限、预算用尽、任务已取消或 attempt 失效时不能重试。取消和失联只记录安全运维事实，不绕过围栏追加任务领域数据。其他任务的重试规则保持原有行为。

取消、中断及失去 attempt 时保留已预占预算，不再由旧执行线程结算或发布失败报告。Worker 清除已处理的中断标志后，由独立终态收敛服务重新锁定并核对任务已经 CANCELLED，才将对应运行中报告收敛为 CANCELLED；不能覆盖成功报告或新 attempt 的结果。数据库暂不可用时保留现有定时收敛兜底。

日志前缀为 `REPORT_AI_BATCH_STARTED`、`REPORT_AI_BATCH_REUSED`、`REPORT_AI_EXECUTION_FAILURE`、`REPORT_AI_RETRY_DECISION`。所有事件带实际任务/attempt 身份；执行失败及决定用 `diagnosticId` 关联。结算、日志或报告持久化失败不能覆盖主要执行故障；预算结算失败时保守禁止继续重试。

取消及失联的运维决定记录不包含模型故障诊断，`diagnosticId` 和剩余预算为 null，不提供不可确认的次数字段；该记录只说明不会重试，不能解释为模型失败。

自动恢复仅复用同任务、同计划、同配置的已验证批次，失败批次不保存，累计预算不清零。手动新任务有独立身份。必须全部批次验证成功才能发布增强报告；失败不能降级为普通报告或把缺失结果伪装为“证据不足”。恢复成功后当前报告恢复成功摘要，历史失败仍保留在追加日志中。

## 本地验证的解释边界

验收使用锁定真实 DSH、实际 KB 扫描所得 800 个独立位置、25 个批次，以及仅在隔离网络可访问的模型协议夹具。DSH 实际执行工具，按分页读取固定证据和源码并写出结果；模型判断为确定性夹具，不代表真实远程模型的判断质量，也不证明已经复现用户外部环境的原始故障。

外部根因仍需对应后端镜像/CLI 版本、真实 attempt、失败批次、退出码与本协议中的可信终态分类。请提供安全诊断，不提供 API Key 或原始含凭据日志。
