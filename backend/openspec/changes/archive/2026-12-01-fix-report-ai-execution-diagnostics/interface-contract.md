# 报告 AI 执行诊断对接契约

本文描述本 change 的实现契约。保持现有请求格式、权限、错误封装和 SSE 类型；本轮不修改前端。路径均为既有后端接口。

## 读取位置

| 入口 | 约定 |
|---|---|
| `GET /api/reports/{reportId}` | 新产生的执行失败放入 `summary.diagnostics`，复核运行摘要 `review.aiSummary.diagnostics` 保留同一安全快照。`summary.errorCode` 保持既有错误码语义。 |
| `GET /api/projects/{projectId}/reports/evaluation` | 沿用报告列表摘要；每个诊断有固定大小上限，不为诊断查询解析完整 manifest 或原始日志。 |
| `GET /api/tasks/{taskId}` | 保持既有 errorCode/errorMessage 和状态字段，不要求新增任意 details 字段；错误消息为安全双语摘要。 |
| `GET /api/tasks/{taskId}/logs`、`log-increments`、`log-content`、`logs/{logId}/download` | 复用日志接口按 attempt 追溯完整安全诊断和 Worker 重试决定；既有参数、游标和分页不变。 |
| 既有项目事件 SSE / 任务日志通知 SSE | 沿用现有状态、日志变化通知与重连流程，读取上述接口取得诊断；不将原始 stderr 放进 SSE。 |

所有入口沿用项目/任务访问守卫；API、持久文件、日志 excerpt、日志下载必须一致满足安全约束。历史无诊断时字段缺省或 null；旧资源/输入错误 diagnostics 保持原协议，新执行诊断以 `schemaVersion` 辨别，不能要求所有历史错误都为 v1。

## 执行失败诊断 v1

| 字段 | 类型与语义 |
|---|---|
| `schemaVersion` | 固定 `report-ai-execution-diagnostic.v1` |
| `diagnosticId` | 服务端生成 UUID，关联同一失败记录和后续决定 |
| `taskId`、`reportId`、`attemptId` | 任务、报告及真实 Worker attempt UUID；发布 nonce 不使用此字段 |
| `batchIndex`、`batchNumber`、`totalBatches` | 零基、一基和总批次；未进入计划时 null |
| `totalItems`、`validatedItems`、`validatedBatches` | 实际固定计划与已验证检查点计数，不能按 UI 百分比推算 |
| `planDigest`、`configurationDigest` | 既有固定身份摘要；未计算时 null，不包含明文配置 |
| `agentType`、`cliVersion`、`versionSource`、`route` | 如 DEEPSEEK_HARNESS、0.1.0-rc.8、MANIFEST_VERIFIED、NATIVE_ADAPTER；版本未经验证为 UNKNOWN |
| `errorCode` | 既有专用码或通用 REPORT_AI_EXECUTION_FAILED，不以未观察到的原因新增伪造错误码 |
| `phase` | PLAN / PREPARE / EXECUTE / VALIDATE_OUTPUT / CLEANUP / UNKNOWN |
| `component` | AGENT_START / SANDBOX / MODEL_REQUEST / PROCESS_IO / EXECUTION / CLEANUP / PROXY / UNKNOWN |
| `category`、`observedSignal`、`signalSource` | 服务端白名单分类、可确认信号与来源；普通输出出现类似文本不等于可信错误 |
| `exitCode`、`exitCodeOrigin` | 真实观察值或 null；来源为 SUPERVISOR / CLI（确有独立观察时）/ NOT_STARTED / UNKNOWN，不把兼容结果的 -1 当真实退出 |
| `timedOut` | 后端截止时间是否触发，无法由启动前异常推算 |
| `budgetMs`、`executionMs`、`cleanupMs`、`totalMs` | 同次执行测量，未知 null；预算单位明确 |
| `cleanup` | COMPLETE / INCOMPLETE / UNKNOWN |
| `stdout`、`stderr` | 只含 observedBytes/retainedBytes/droppedBytes/truncated/captureComplete 元数据，不含原文 |
| `retryable` | 此失败分类是否允许恢复，不等于一定有剩余 attempt 或预算 |
| `message`、`messageEn` | 稳定双语错误摘要，总摘要上限 2048 UTF-8 bytes |
| `recoveryAction`、`recoveryMessage`、`recoveryMessageEn` | 稳定恢复动作及双语说明，不含真实地址或命令 |
| `secondaryFailures` | 最多 4 个安全分类条目，描述结算/清理/持久化次要故障；超出记录计数，不能覆盖主要故障 |

单个序列化诊断最多 16 KiB。`stdout`/`stderr` 计数为输入流计量而非前端字符串长度；派生摘要计数不得混用。所有字段可空规则须由单元测试和脱敏夹具验证。

## 日志事件

用单行前缀加 JSON：`REPORT_AI_BATCH_STARTED`、`REPORT_AI_BATCH_REUSED`、`REPORT_AI_EXECUTION_FAILURE`、`REPORT_AI_RETRY_DECISION`。开始/复用事件只包含安全身份和计数；失败事件使用上述诊断；决策事件包含 `diagnosticId/taskId/attemptId`、`retryable`、`retryScheduled`、`decisionReason`、已用/最大 attempts 及剩余预算（不可得则 null）。

决策原因至少区分 `RETRY_ALLOWED`、`NON_RETRYABLE`、`ATTEMPTS_EXHAUSTED`、`BUDGET_EXHAUSTED`、`CANCELLED`、`ATTEMPT_LOST`、`CLEANUP_INCOMPLETE`。失去 attempt 后不向当前任务领域追加记录，仅可写关联旧身份的安全运维日志；不要为满足字段完整而绕过围栏。

取消/失联的运维决定是最小安全记录：保留真实 taskId/attemptId、decisionReason 和两个 false 的重试字段，diagnosticId/remainingBudgetSeconds 为 null，无法确认的 attempt/maxAttempts 字段缺省。取消报告的收尾由独立终态服务重新锁定已取消任务执行，不允许旧 attempt 发布业务结果。

失败报告仅展示最近一次失败摘要；后续成功后其当前摘要恢复成功语义，旧失败仍留在追加任务日志。不得把后端分类猜测展示成已证实上游根因。

## 脱敏与联调夹具

`src/test/fixtures/report_ai_execution_diagnostics.json` 提供可复用、纯假身份的契约片段，覆盖已知启动/认证/限流/服务错误、无输出 UNKNOWN、超时、清理失败、计划前失败、第二批恢复和旧无 diagnostics 的响应。夹具注明是合成期望结构，不是假装采自外部故障；真实 DSH 验收记录另存于本地证据目录。

安全反例覆盖真实密钥替代哨兵、Authorization/Bearer、URL userinfo/query、跨块及头尾边界秘密、中文/emoji、ANSI/控制符、源码/提示词回显、超长上游正文。验收同时检查报告 JSON、数据库诊断字段、任务日志文件、下载、增量、SSE 与 Worker 日志，不能只检查界面 excerpt。

已有 `REPORT_AI_TIMEOUT`、`REPORT_AI_SANDBOX_UNAVAILABLE` 和资源/输入专用码保持兼容；临时失败的重试采用既有队列行为。配置 readiness 仍表示配置与已知执行条件，不以历史 probe 成功或本次错误自动禁用个人 profile。
