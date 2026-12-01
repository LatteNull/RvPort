# 第一步：结果评估接口对照（2026-11-20）

## 核对基线与证据范围

本轮从本地提交 `2a89d86` 开始；后端源码与已合并 PR 22 的 `fc125e1` 一致，未修改后端。接口以后端控制器、服务、数据库查询及本轮独立实例实际响应为准。

在 Docker 内从当前 `backend/src`、`backend/pom.xml` 重新编译 JAR，再装入保留原工具链的独立运行镜像 `rvport-assessment-step1-backend:local`；没有用旧 JAR 代替当前源码验证。独立 Compose 项目 `rvport-assessment-step1-1120` 使用专用网络、五个新卷和 API 端口 38080。默认 8080 与其数据库、队列和运行卷不变。

HTTP 探测分两部分：

- 新建项目、源码 ZIP 上传、鉴权、CSRF、无分析来源的 readiness/input-preview/latest、个人模型绑定读取：真实接口与新建数据。
- 报告详情、草稿、源码不可读、幂等、冲突和确认：在独立数据库载入明确标记的报告夹具，再调用真实服务。该报告并非扫描或生成任务产生，不能作为标准/AI 生成成功或真实四类扫描验收证据。

原始证据保存在仓库根 `.migration-reports/assessment-step1-20261120/`，不进入公开源码。`bootstrap-results.json`、`verify-results.json` 和 `extra-results.json` 记录方法、路径和实际状态码；对应 JSON 保存响应，SSE 帧单独保存。

## 接口对照

下表路径均省略 `/api`。所有普通成功响应由现有 request 层解包 `data`；错误实际为顶层 `code/message/details/traceId/timestamp`，保留 Axios 错误及状态，不转成空列表。

| 能力           | 方法与路径                                                   | 请求及实际响应重点                                                                                                                                                                                                        | 前端基础层与本轮验证                                                                                                                                                            |
| -------------- | ------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 生成资格       | GET `/projects/{id}/reports/evaluation/readiness`            | 可选 sourceRevisionId；sources 固定包含四类；缺失来源 status/runId 等可为 null；含 selectionToken、两种 canGenerate、aiBlockers、重新生成基线及 currentFixList                                                            | 新增 getAssessmentReadiness；实测无源码及上传后未分析；canGenerateStandard/Ai 均为 false，未配置模型返回明确 blocker                                                            |
| 候选预览       | GET `…/input-preview`                                        | 复用 ReviewItemQuery 分页过滤；返回 PageResponse，不带 draftSummary                                                                                                                                                       | 新增 getAssessmentInputPreview；实测空 items、total=0                                                                                                                           |
| 生成           | POST `/projects/{id}/reports/evaluation`                     | mode、selectionToken、sourceRevisionId、baseReportId、expectedDraftVersion；独立 Idempotency-Key；成功为现有任务结构加 reportId                                                                                           | 新增 generateAssessment；字段以服务实现为准；实测无源码 409 REPORT_SOURCE_REQUIRED、旧请求体 500；成功入队及两种生成模式留到第二步                                              |
| 当前报告与执行 | GET `…/latest`                                               | currentReport/latestGeneration 是不同对象；context.sourceRevisionId 可空；freshness、重新生成基线、currentFixList；execution/result 仍有别名                                                                              | 新增 getAssessmentLatest；空项目及报告夹具实测；失败尝试保留上一报告仅已建立契约测试，业务流留第二步                                                                            |
| 报告历史与详情 | GET `/projects/{id}/reports/evaluation`；GET `/reports/{id}` | 历史为 PageResponse；详情顶层仍为原 ReportResponse，复核元数据放在 review，不在顶层                                                                                                                                       | 复用 assessment-report.ts 现有读取；给权威 ProjectEvaluationReport 补充 review 类型，不建立重复报告类型；实测夹具历史与详情                                                     |
| 全局复核列表   | GET `/reports/{id}/review-items`                             | page 默认 1、pageSize 默认 50，最大 200；draftVersion、reviewState、origin、sourceType、findingKind、riskLevel、fileKey、keyword、sortBy/sortOrder；响应含 draftVersion、全局 draftSummary、filteredSummary、当前页 items | 新增 getAssessmentReviewItems；实测单页、过滤为空仍保留全局 pending=1、非法 pageSize 400、旧版本 409                                                                            |
| 单项详情及审计 | GET `…/review-items/{itemId}`                                | include=history 时 history 独立分页，historyPage/historyPageSize；有 originalSnapshot/originalEvidence、aiReview、locations、manualDetails、inheritance、可写性                                                           | 新增 getAssessmentReviewItem；实测无定位条目及空审计分页                                                                                                                        |
| 单条/批量复核  | PATCH `…/review-items`                                       | expectedVersion、1..500 items；动作 INCLUDE/EXCLUDE/RESTORE，EXCLUDE 必须 reason；返回 changedItems、draftSummary.version、confirmationState、当前确认引用                                                                | 新增 patchAssessmentReviewItems；实测单条排除、缺原因 400、版本冲突 409、同键重放及异请求复用键 409；跨页批量交互留第四步                                                       |
| 人工补充       | POST `…/review-items`                                        | expectedVersion、fileKey、sourceContentHash、range、description、repairReason，可选中英文 title/说明；行列 1-based、UTF-16，终点不含；返回 item 和草稿摘要                                                                | 新增 addAssessmentManualItem；实测固定源码不可读时 409 SOURCE_CONTEXT_UNAVAILABLE；正常补充、范围边界与 hash 冲突留第五步                                                       |
| 源码树         | GET `/reports/{id}/source-files`                             | parentKey/keyword/page/pageSize；返回 fileKey/path/name/parentKey/kind、contextAvailable、原因及问题计数                                                                                                                  | 新增 getAssessmentSourceFiles；实测夹具目录根节点；零发现和完整目录浏览留第三步                                                                                                 |
| 固定源码区间   | GET `…/source-files/{fileKey}/context`                       | startLine/endLine 包含两端，单次最多 500 行；返回 contentHash、totalLines、lines[{lineNumber,text}]；不可读为 contextAvailable=false、原因、空 lines                                                                      | 新增 getAssessmentSourceContext，对 fileKey 做路径编码；实测不可读响应；不复用旧 code-files/context 的 fromLine/lines 参数                                                      |
| 确认清单       | POST `/reports/{id}/fix-list-confirmations`                  | expectedVersion 和独立 Idempotency-Key；服务端检查全局 pending；返回 confirmationId、itemCount、reviewedItemCount、confirmedBy/confirmedAt、confirmationState                                                             | 新增 confirmAssessmentFixList；实测 pending 时 409 REPORT_PENDING_REVIEW、全部排除后 CONFIRMED_EMPTY                                                                            |
| 确认历史列表   | GET `…/fix-list-confirmations`                               | page/pageSize；每项是 id、draftVersion、itemCount、reviewedItemCount、confirmedBy、confirmedAt，不含完整详情的全部字段                                                                                                    | 新增 getAssessmentConfirmations；实测列表，不错误声明为完整确认详情                                                                                                             |
| 确认详情       | GET `…/fix-list-confirmations/{confirmationId}`              | scope=ALL/TO_FIX、分页；条目为 itemId/reviewState/snapshot，snapshot 为数据库下划线字段快照；有 availableForCurrentWorkflow                                                                                               | 新增 getAssessmentConfirmation 与独立 ConfirmedReviewItem 类型；实测 ALL 有排除快照、TO_FIX 为空，不强转为 ReviewItem                                                           |
| 任务详情       | GET `/tasks/{taskId}`                                        | 现有 TaskResponse，resource 不保证 reportId，生成响应另给 reportId                                                                                                                                                        | 复用 build-validation.ts 的 getProjectTask；实测夹具任务读取，未验证真实生成任务终态                                                                                            |
| 项目事件       | GET `/projects/{id}/task-events`                             | text/event-stream；id 是数字游标，event 是事件名，data 为 JSON；afterEventId 优先于 Last-Event-ID；默认订阅从最新游标开始                                                                                                 | 复用 useProjectTaskEvents；实测源码上传的 project.context.changed 帧、Last-Event-ID 续读、afterEventId 优先级及非法游标 400；未改动事件订阅或页面缓存刷新，生成事件接入留第二步 |
| 个人模型绑定   | GET/PATCH `/me/model-stage-assignments`                      | REPORT_AI_REVIEW；现有 API/类型已支持该 stage，不使用项目 localStorage 绑定                                                                                                                                               | 复用 api/admin/models.ts；实测未绑定读取；实际配置与 AI 运行留第二步，不为联调调用外部模型                                                                                      |

## 缓存与写操作约定

新增 `assessmentReviewQueryKeys` 领域工厂。项目侧按 projectId/sourceRevisionId 区分 readiness/latest/preview；报告侧按 reportId、草稿版本、分页、过滤、详情审计分页、目录与源码区间、confirmationId/scope 区分。报告前缀可统一失效该报告缓存，不影响其他报告或项目资格。当前未在页面建立新查询订阅，后续步骤接入时再处理事件及 Context 变化失效。

所有写方法必须由调用者显式传入 Idempotency-Key。同一请求失败后可复用原 key；新操作换 key，基础层不自动生成新键、重试或吞掉 409。请求层继续统一处理 CSRF、会话和错误信息。

## 已确认差异与后续入口

后端待处理项见 [后端交接清单](backend-handoff.md)。本步新增 API 不替换现有 Mock 页面，不修改样式和后端。下一步先接标准报告生成及恢复，使用本表的实际字段与错误结构；不得直接复用旧 useAiEnhancement 请求。
