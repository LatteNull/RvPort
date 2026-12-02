# Design

## 契约来源

以后端 `backend/docs/report-review.zh-CN.md`、`backend/openspec/specs/report-ai-review/`、`report-review-workspace/` 和 `report-review-transition/` 及对应控制器的实际请求响应为准。归档的 `contract-gaps.md` 记录于本次后端合入之前，不能作为当前缺失接口的证据。

## 数据与状态

`readiness` 是生成资格和 Context 的权威来源。生成提交其 `sourceRevisionId`、`selectionToken`、`regenerationBaseReportId` 与 `regenerationBaseDraftVersion`，模式为 `STANDARD` 或 `AI_ENHANCED`。每个不同写操作生成独立 `Idempotency-Key`；失败重试同一请求复用原键。任务成功不从定时器推断，使用既有任务详情与事件流，随后读取 `latest.currentReport` 和报告详情。`latestGeneration` 只表示最近一次尝试，不覆盖上一份仍可用的报告。

报告草稿由 `review-items` 的 `draftVersion`、`draftSummary` 和 `filteredSummary` 驱动。列表分页、搜索和过滤始终在服务端进行；文件树只含已知源码，依赖及无定位问题仍在全局列表。单条与批量操作调用相同 PATCH，排除原因必填；409 后刷新权威草稿并提示重新操作。确认以服务端全局待复核计数为准，`CONFIRMED_EMPTY` 与 `UNCONFIRMED` 明确区分。迁移修复入口只取当前可用且非空的确认清单。

Monaco 选区使用 1-based 行及 UTF-16 列、终点不含。编辑器显示的内容必须来自固定源码的分段 context，提交 `fileKey`、`sourceContentHash`、range、描述与修复原因；不得提交浏览器自造源码或用本地选区绕过服务端校验。源码不可读时仍显示文件和原因，禁止人工补充。

模型配置读取和写入个人 `/me/model-stage-assignments` 中的 `REPORT_AI_REVIEW`。生成按钮依据 readiness 的 `canGenerateStandard`、`canGenerateAi` 与 `aiBlockers`，不依据本地预览绑定。

## 分步实施

按 [分步联调任务](tasks.md) 依次执行：接口契约、报告生成与恢复、问题列表与源码浏览、单条与批量复核、人工补充、确认清单与历史、清理与整体验收。每步验收后再继续，沿用现有工作台和样式，不重新替换页面入口。

## 跨端影响

当前阶段先不修改后端。下述内容是待核对的契约关注点，不代表已确认缺陷或已授权实施；实际缺口和证据记入 `backend-handoff.md`，需要后端修改时先向用户说明。

当前通用阶段 readiness 的 `INCLUDED_FINDINGS` 名称与新生成规则不符。保持旧 key 的兼容性时，应提供准确的“分析来源已就绪”原因码或说明，前端生成逻辑不再消费该 key。review-items 的 keyword 搜索需覆盖界面承诺的标题、文件、原始证据、AI 依据和人工说明；后端改动及单元测试单独列入交付汇总。大报告性能先测量，再决定是否优化，不以猜测扩大本次后端修改。

## 验证

前端通过 Docker 执行 lint、类型检查、完整普通单测和生产构建；前端覆盖率按项目当前约定暂不验收。后端如有代码改动，在 Docker 中执行单元测试与整体及受影响模块 90% 行、分支覆盖率门槛。使用独立 Compose 项目、数据库和对象卷完成报告正常、零发现、失败保留、跨页复核、人工补充、空清单、并发冲突与历史只读联调；最终从根目录完整构建，在独立 Compose 项目以一次 `docker compose up -d --wait` 启动全部默认服务。默认 8080 为用户日常联调后端，本轮不自动更新默认部署。
