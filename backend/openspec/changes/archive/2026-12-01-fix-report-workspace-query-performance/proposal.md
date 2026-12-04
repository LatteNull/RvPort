## Why

报告源码文件树和复核项列表复用全量 `items()` 查询，逐项从大 manifest 提取展示证据，再在 Java 中分页；分页参数没有限制实际读取成本。独立本地 800 项、38,933,899 bytes 快照已测得两个 HTTP 请求分别 31.483 秒、31.682 秒，共享 SQL 31.033 秒，文件计数所需的轻量聚合仅 1.878 毫秒，需要修复后端读取路径。

## What Changes

- 为固定源码目录、复核项检索及页面展示拆分轻量读取模型，禁止文件树读取完整复核正文或整份报告快照。
- 将复核项过滤、排序、分页及完整集合计数放在数据库执行，展示字段仅加载当前页；消除逐项提取整份 manifest 的读放大。
- 保留现有路径、参数、响应字段、字面正文搜索、空值/Unicode/排序语义、文件树范围、统计口径、草稿版本、Context 有效性和项目权限。
- 明确派生索引的发布、人工增改、既有报告补齐及事务一致性，不重写报告事实，不要求重新生成历史报告，不依赖请求首次执行全量迁移。
- 增加至少 800 项与大快照的 SQL/HTTP 性能回归，覆盖关键词、分页、并发人工处置、跨用户访问及冷热读取。
- 完成 Docker 默认独立单测、整体及受影响完整模块至少 90% 行/分支覆盖率、实际覆盖率采集门禁和完整独立本地 Compose 验收。

## Capabilities

### New Capabilities

无独立新增业务能力。

### Modified Capabilities

- `report-review-workspace`：明确有界分页和固定源码索引查询、展示证据按条读取、公开正文搜索等价性、派生索引一致性及大数据性能验收。

## Impact

- 后端 `ReviewWorkspaceRepository/Service`、`ReviewItemQuery`、`ReviewDisplayTextExtractor`、`ReportSourceWorkspaceService` 及报告发布/草稿写入调用点；可能新增派生表/列、索引及受控历史补齐流程。
- 主接口 `GET /api/reports/{reportId}/source-files`、`GET /api/reports/{reportId}/review-items` 不变；共享详情、处置响应、固定源码 context/search、确认快照和历史读取需要兼容回归。
- 保持 `dev`，仅修改后端；不修改前端、工具源码或远程环境，不新增搜索基础设施，不调整前端超时，不改变 AI 执行协议。
- 前端同事提供的报告 ID 位于其环境，本地未访问该报告；上述数字来自独立同类数据，不能冒充现场测量。已有 `fix-report-ai-execution-diagnostics` 已归档，其代码与验收成果保留，不并入或重开该 change。
