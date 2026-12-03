# 报告工作区查询与升级说明

`source-files` 和 `review-items` 保留现有 URL、参数、响应字段及项目权限。前端无需增加参数或放宽超时。

## 读取路径

- 文件树使用 `report_file_contexts` 中的固定文件，另查询按 fileKey、相对路径和复核状态分组的数量。目录按路径祖先累加；不读取 manifest、条目正文或源码制品。零发现、不可读文件仍保留，未知路径不生成树节点。
- 文件树接口返回当前父目录的直接子节点并分页，不是一次返回整棵树；不传 `parentKey` 时返回根层。有关键词时在全部已知节点路径中检索再分页。后端仍构造轻量文件树以保留目录与搜索语义，但不再为此加载全量问题正文。
- 复核列表先校验参数，然后在 PostgreSQL 过滤、排序、计数并执行 LIMIT/OFFSET。只返回当前页的原始、AI、人工和固定展示证据。`total/filteredSummary` 是完整过滤集合，`draftSummary` 仍是全局口径。
- 正文检索使用原有公开字段白名单，分别保存 Locale.ROOT 小写文本片段。`%`、`_` 和反斜杠按字面匹配，不拼接字段，不搜索内部 ID、哈希或未知 JSON 字段。
- 文本排序保存 UTF-16BE 键，维持 Java String 顺序；行号空值、风险等级顺序和主排序降序时 ID 升序平局规则不变。
- 单次列表及文件树读取使用只读 REPEATABLE READ 事务。后续携带旧 draftVersion 的请求仍返回原有 409。

## 派生投影与写入

新增迁移 `0143-report-query-projection.sql` 创建 `report_item_query_projections` 和 `report_query_projection_state`，原始报告、审计、确认快照及下载制品不变。查询投影通过 report/item 复合外键限定归属。

发布报告时在原有事务及任务围栏内初始化文件索引和条目投影。人工新增、保留、排除和恢复在现有事务内同步检索投影；状态计数直接读取实时条目标量。失败回滚及幂等重放沿用原有规则。

数据库触发器标记旧应用写入造成的派生数据失效，避免回滚应用后再升级时误信旧 READY 状态。AI 迁移应用、失败回写和回滚仅修改 `migrationState`、`migrationRunId`、`migrationResultVersion`、`migrationPublicationOperationId`、`migrationInputSourceRevisionId` 和 `migrationResultCommit`；这些字段不参与公开搜索、原因码解释、筛选或排序，因而无需重建查询投影。它们仍从条目原始快照实时返回，不被派生展示替代。

## 启动与历史数据

`ReportQueryProjectionStartup` 在数据库初始化后、应用对外就绪及消费者启动前执行补齐。每报告使用既有项目锁和独立事务，等待锁后重新检查，多个 API/Worker 不重复补齐。每份 manifest 仅读取一次，条目按 100 条分批建投影。失败回滚当前报告；重启跳过已完整的报告，再继续未完成项。

完整性检查包括 schemaVersion、READY、固定文件数量和所有条目的投影存在性。缺失时 GET 返回 `503 REPORT_QUERY_PROJECTION_UNAVAILABLE` 及中英文说明，不静默漏项，也不在 GET 内展开大快照修复。无复核草稿的历史报告仍按原有规则展示，补齐不创建虚假草稿。

升级需先在独立本地数据库演练。应用回滚可保留新增表和触发器；原数据未重写，但旧应用会恢复原有查询成本。再次升级由启动补齐验证派生数据。不要手工将 READY 改为 true 来绕过失败。

## 联调核对

检查根目录/子目录、文件关键词、零发现文件、正文独有关键词、特殊字符、深页/空页、所有排序、人工处置后的搜索和统计、历史固定源码以及跨项目访问。源码 context/search 保留内容摘要校验和 500 行上下文限制。

性能与覆盖率的实际命令、数据、结果及证据位置见本 change 的 `acceptance-results.md`；设计目标不能当成已验证结果。
