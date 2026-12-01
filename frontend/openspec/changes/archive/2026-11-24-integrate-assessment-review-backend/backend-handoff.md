# 第二步新增交接项（2026-11-20）

后端仍无源码修改。以下问题来自独立项目真实队列和 worker 联调，证据保存在根 `.migration-reports/assessment-step2-20261120/`，完整范围见 [生成联调](generation-integration.md)。

## worker 重启时任务可能留在 QUEUED，消息却已进入死信

- 复现过程：停止独立 worker，通过报告生成 API 入队，重启 API 后仍可读到同一排队任务，再启动 worker。
- 实际：`TaskAttemptService.claim` 在 worker 注册查询处分支抛出 TaskAttemptLostException；监听器快速重试至 attempt=3 后进入 DLQ，任务仍保持 QUEUED。
- 判断：代码及日志与消费者启动早于首个心跳注册提交的竞态一致，具体时序仍需后端确认。至少应保证注册成功后才接收任务，或对尚未注册的领取失败作适当重试/状态收敛，不能使页面无限显示排队。
- 本次处理：保留原死信，确认 worker 已注册后只重投已核对 ID 的独立消息；随后标准生成成功。没有修改后端或默认消息队列。
- 证据：worker-initial.log、redrive.json、finish-normal-task.json 及恢复前后 HTTP 记录；这次人工恢复不代表自动恢复边界已通过。

## readiness 的 AI 配置资格不代表沙箱可执行

- 独立用户保存个人 REPORT_AI_REVIEW 绑定后 canGenerateAi=true、aiBlockers=[]，但真实任务失败，错误为 REPORT_AI_SANDBOX_UNAVAILABLE。
- 只读能力查询：root UID、x86_64 容器，Landlock ABI 查询返回 -1、errno=38（ENOSYS）。本步未放宽或绕过沙箱。
- 后续需要明确部署环境对该能力的要求，并考虑生成前返回可解释的运行环境 blocker；当前 readiness 只核对个人模型/Runtime 配置，容易让用户以为可以实际执行。
- 失败时上一份可用报告确实保留；AI 正常输出成功路径尚未验证。
- 证据：sandbox-capability.json、ai-ai-task.json、ai-blocked-failure-retains-report.json。

---

# 第一步联调：当前后端待处理项（2026-11-20）

当前后端未修改。以下是重新联调确认的实际差异，与下方已撤销补丁的历史记录分开；不能将旧验证结果当成本轮修复证据。

## 1. 非法生成字段返回 500

- 复现：在有效登录、CSRF 和 Idempotency-Key 下，向 `POST /api/projects/{projectId}/reports/evaluation` 发送 `{"useAiEnhancement":false}`。
- 实际：HTTP 500、`INTERNAL_ERROR`。独立实例日志显示 `HttpMessageNotReadableException`，内部原因是 `ReportGenerateRequest.rejectUnknown` 抛出的 `REPORT_REQUEST_INVALID`。
- 期望：未知字段或非法请求应返回可解释的 HTTP 400；不要求接受旧字段，不增加旧接口兼容。
- 影响：新前端基础层将发送正确字段，正常接入可继续；非法参数诊断和接口错误契约仍需后端修复及测试。
- 证据：根目录 `.migration-reports/assessment-step1-20261120/bootstrap-invalid-generation.json`、`backend-http-diagnostics.log`。

## 2. 搜索范围小于工作台计划范围

- 实际代码：`ReviewItemQuery.matches` 仅检查 `title`、`titleEn`、`relativePath`，不检查 `originalSnapshot`、`aiReview` 或 `manualDetails` 正文。
- 真实 HTTP 探测：报告夹具的证据含 `contract-evidence-only`，列表总数为 1；以该正文为 keyword 返回 total=0。
- 期望：按当前工作台方案搜索原始证据、AI 依据及人工说明；避免前端只搜索当前页造成分页和统计不一致。
- 影响：第三步如继续承诺全文搜索，需要后端扩展并测试；仅标题/路径搜索可先接入，但展示必须清楚说明实际范围。当前不擅自缩小需求，也不修改后端。
- 证据：`verify-review-list.json`、`verify-search-evidence.json`，同上证据目录。

## 已核对但不要求改后端的结构差异

- 确认快照条目是 `{ itemId, reviewState, snapshot }`；snapshot 为数据库下划线字段，前端已用独立类型表示，后续在历史展示层解释。
- 通用 readiness 仍使用 `INCLUDED_FINDINGS` / `INCLUDED_FINDINGS_READY`，服务端实际依据 `selected.canGenerate()`，并非要求发现数大于零。第二步生成资格使用报告专用 readiness，旧提示名称不作为本步后端改动项。
- 个人 REPORT_AI_REVIEW 的 API 与前端 stage 类型已存在，沿用个人绑定；不恢复项目 localStorage 预览作为资格依据。

---

以下为历史记录，相关后端改动已撤销。

# 当前状态：后端修改已全部撤销

2026-11-20 按用户要求，后端所有未提交源码、测试和文档修改均已恢复到 PR 22 的 `fc125e1`。以下为历史操作记录，不是当前待交接改动。撤销前补丁保存在 `/tmp/rvport-backend-before-revert-20261120.patch`。

# 后端交接清单

本轮跨端收尾记录在前端 OpenSpec change 中；后端 OpenSpec 未新建或修改。以下后端工作区改动尚未提交，供后端同事单独审查、接收。

## 代码改动

1. `ReviewItemQuery` 的 `keyword` 匹配除标题、中英文标题和路径外，递归检索 `originalSnapshot`、`aiReview`、`manualDetails` 中的字符串。大小写不敏感；不把 ID 或非字符串字段当作正文匹配。对应 `ReviewItemQueryTests` 增加正常、大小写和不匹配路径。
2. `StageReadinessService` 保留旧前置条件 key `INCLUDED_FINDINGS` 以兼容已有消费端，但满足条件时的原因码改为 `REPORT_ANALYSIS_READY`，使提示与“当前分析来源已就绪”一致。对应 `StageReadinessServiceTests` 更新断言。
3. `backend/docs/report-review.zh-CN.md` 补充搜索范围、兼容 key 与原因码语义。

本地部署时，旧库中 27 条 `MIGRATION_INPUT_REF` 报告输入阻止 `0133` 迁移。遵照用户要求，已备份数据库并删除这 27 条旧输入；没有修改迁移脚本或 `ReportInputType` 来兼容旧数据。此数据库操作不属于待交接的后端源码改动。

## 验证证据

在独立 Docker 后端单测容器中执行完整 Maven verify：1861 项测试，0 失败、6 跳过。JaCoCo 整体行覆盖率 96.42%、分支覆盖率 91.46%；`StageReadinessService` 行 97.77%、分支 91.89%；`ReviewItemQuery` 行 100%、分支 91.86%。导出报告位于根目录 `.migration-reports/assessment-review-20261119/backend-jacoco` 和 `backend-surefire`，命令日志位于 `/tmp/rvport-backend-unit-assessment-1119.log`。

上述仅证明后端单元验证通过；前后端联调及最终 Compose 验收须以当前整仓源码重新执行。未执行 Git 提交或推送。

## PR 22 同步后的补充修改

- `backend/pom.xml`：Surefire 使用 `@{argLine} -Xmx512m`，保留 JaCoCo agent 注入；PR 22 原配置只设置堆上限，会使覆盖率报告和门禁被跳过。
- `SourceDeployExecutorTests`：补充失败任务复用既有部署记录与同任务已成功记录的分支验证。
- 当前源码完整 Maven verify：1864 项、0 失败、6 跳过，所有覆盖率门禁通过；source.deploy 包分支 90%。最终报告：`.migration-reports/pr22-sync-20261120/backend-jacoco-final`，日志 `/tmp/rvport-pr22-backend-tests-serial.log`。
