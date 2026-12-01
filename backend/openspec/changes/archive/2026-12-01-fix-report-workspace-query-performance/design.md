## Context

当前 `ReviewWorkspaceRepository.SELECT_ITEMS` 对所有条目执行 `manifest->'displayEvidence'->'items'->id`，`items()` 不带 LIMIT。`ReviewWorkspaceService.list()` 在其结果上执行 `filteredPage()`；`ReportSourceWorkspaceService.files()` 另外反序列化整个 manifest，再为每个目录/文件遍历全部条目。页大小 10/50 无法限制这些工作。

独立本地报告的 800 项、100 文件、38,933,899 bytes manifest：文件树 HTTP 31.483 秒、列表 HTTP 31.682 秒、共享 SQL 31.033 秒（shared buffer hits 1,149,239）；仅文件计数聚合 1.878 毫秒。这是本地同类数据证据，并非前端同事环境的报告实测。此前 readiness 已改为 `inheritanceItems()`，本次不恢复该重查询。

现有固定源码 `report_file_contexts` 在 `ReportReviewPublication` 中按 manifest 全文件写入，包含零发现和不可读文件，可以复用；`ReviewItemQuery` 和 `ReviewDisplayTextExtractor` 是当前过滤、排序、公开正文白名单的语义参照。`MigrationStatusWriter` 也会更新条目，不能仅接入手动 PATCH。

## Goals / Non-Goals

**Goals:**
- 两个接口去掉全量重正文加载和逐项大快照提取，列表用数据库过滤/排序/分页，文件树只消费固定文件索引与标量计数。
- 请求/响应与业务含义保持一致；公开正文搜索、全局与过滤计数、固定源码、草稿版本和权限可验证。
- 无需清空已有报告或重新生成报告即可使用优化；派生数据可重建，有失败与并发保护。
- 提供可重复 SQL/HTTP 性能证据、独立单元测试、90% 行/分支门禁及完整隔离 Compose 验收。

**Non-Goals:**
- 不改前端、工具、远程部署，不增加搜索服务或产品 Compose 服务。
- 不改变 AI 结论、风险规则、确认语义、模型配置、Agent 协议或 SSE 事件类型。
- 不将调整客户端超时、全局缓存整份报告或首次请求重新解析大快照作为修复。
- 不顺带重做全部导出/确认业务；共享读取变化必须兼容回归，发现范围外问题单独记录。

## Decisions

### 1. 用独立派生查询模型消除读放大

为条目增加按 `(report_id,item_id)` 唯一定位的派生投影（推荐独立表），包含固定 `displayEvidence`、`displayEvidenceOrigin`、公开搜索文本片段、风险/类型筛选标量及必要排序键；通过外键关联本报告条目。保存投影 schemaVersion 与报告级完整性标记，缺失投影不能通过 inner join 静默丢项。

展示证据优先保持 manifest 中已有固定值；无固定值时使用现有 `ReasonDescriptionResolver` 回退，保留 READ_TIME/SNAPSHOT 的来源语义。投影不能改写 manifest、原始条目证据或已下载制品，单页只取本页正文。`originalEvidence` 等字段保留既有输出，不用“变轻”作为删除字段的理由。

不选仅给原 SQL 加 LIMIT：它虽可减少提取次数，仍对本页每条反复读取大 JSON，且不能解决正文搜索与文件树。也不选把全量 manifest 搬到 Java 缓存：那会转移内存成本并产生跨草稿版本缓存问题。

### 2. 文件树复用固定源码索引

新增按 reportId 读取 `report_file_contexts` 的轻量方法，返回构树必需字段，不下载源码制品、不读取完整 manifest。先按条目 fileKey/relativePath/reviewState 聚合标量计数，再构建目录层级和祖先累计，避免每个节点重复扫描全部条目。

仅已知源码产生树节点；保留零发现、不可读文件和 reasonCode。文件计数与目录子树计数沿用当前 fileKey/路径归属，依赖/未知位置项保留在全局列表，不伪造文件。若历史固定文件索引缺失，由受控补齐恢复，不能把缺索引解释为无源码。

保留 parentKey 校验、dir-key 生成、路径稳定顺序：无 keyword 时只取指定父级直接子节点；有非空 keyword 时在全部已知节点路径搜索，仍先校验传入 parentKey。允许在 Java 对轻量文件节点构树和分页，不允许加载条目正文作为计数输入。已知文件数量本身带来的 O(F + 聚合路径深度) 成本与条目证据字节量解耦。

### 3. 列表过滤和排序在数据库完成

参数校验先行，构造受控谓词与排序表达式，不把 sortBy/sortOrder/keyword 拼接成任意 SQL。按完整匹配集合计数和聚合，再用稳定 ORDER BY、LIMIT/OFFSET 取 ID，最后补取本页原始/AI/人工/展示字段及 hasManualDecision。全局摘要独立于过滤摘要；空页仍返回准确 total、摘要及版本。

复用轻量查询参数/语义组件；`ReviewItemQuery` 仍可供预览、确认列表等现有内存调用使用，不为优化主列表强行改变其他入口。

排序需逐项对照当前 Java comparator：字段默认 createdAt，主键可升降，平局 UUID 字符串始终升序；line 的 null 排序、风险顺序 CRITICAL/HIGH/MEDIUM/LOW/INFO/COMMENT/未知、文本 null 转空字符串均保持。不能无验证地用数据库默认 collation、timestamp 排序或 UUID 本地比较替代现有比较。推荐由共享投影生成文本排序键（必要时 UTF-16BE bytea，对齐 Java String 顺序），以中文、补充平面字符、同时间不同 ID、带偏移时间证明等价。

### 4. 搜索按文本片段保持字面语义

复用 `ReviewDisplayTextExtractor` 的字段/容器白名单、深度上限及类型处理，生成每个公开文本片段的 `Locale.ROOT` 小写值。查询关键词保持现有 trim/长度/大小写规则，用绑定参数进行片段内字面子串匹配。不能直接搜索 JSON 文本，不能把多个字段拼成一个字符串造成跨字段误命中；`%`、`_`、反斜杠均是字面字符，不引入正则、分词、词干或前缀限定。

搜索覆盖 title/titleEn/relativePath/exclusionReason/En 和 originalSnapshot、aiReview、manualDetails、displayEvidence 的公开正文；隐藏 ID、hash 和未知 JSON 字段不能命中。新投影与旧提取器在正常、缺省、数组、异常结构、深度边界及 Unicode 上做对照测试。初期可扫描本报告的搜索投影，避免为 800 项场景新增外部搜索依赖；证据显示需要索引时在 PostgreSQL 内评估，仍保持字面语义。

### 5. 写入、历史补齐与并发一致性

新报告发布时用已有 manifest 对象生成固定展示投影和完整源码索引，同报告发布、draft 初始化与完整性标记在现有发布事务/attempt 围栏内提交；不能发布只有部分索引的成功报告。

人工新增/INCLUDE/EXCLUDE/RESTORE 在现有项目锁及 expectedVersion 事务中同步搜索/排序相关投影；幂等重试不得重复建行或增加草稿版本。`MigrationStatusWriter` 的应用/回滚/恢复也纳入写入点审计：改变公开正文或排序筛选事实的路径必须同步投影，或证明所变字段不参与该投影。状态计数优先直接读取当前条目标量，避免另存一份容易失效的累计数。

单次列表响应使用短的 PostgreSQL REPEATABLE READ 只读事务，使授权后取得的 draftVersion、全局/过滤计数和当前页处于同一读取快照；不持有排他项目锁。相邻请求可看到更新版本，携带旧 draftVersion 继续按现有 409 拒绝，不声称跨请求分页完全不受写入影响。

采用新增数据库迁移及后端受控补齐步骤，逐报告、幂等处理已有可复核报告；每份大 manifest 最多顺序读取一次，条目分批写入。与既有项目/draft 锁顺序一致，复核版本及 migrationProjectionVersion 校验后才标记完整，失败回滚当前报告，不修改报告业务版本或追加人工事件。服务对外就绪前完成必要补齐，不把补齐工作放入 GET；多 API/Worker 启动需要单执行协调，避免重复补齐和消费者写入竞争。缺少复核数据的历史报告保持既有不可用语义，不凭空初始化草稿。

补齐必须在独立旧库夹具验证，禁止清空用户数据作为迁移。实现需记录耗时/报告数/失败 ID 等安全运维摘要；不记录正文和密钥。字段名及启动挂接位置由实施时确认，但上述完整性与 GET 无重补齐约束不可弱化。

### 6. 共享读取与权限

`items()`/`item()` 若改用投影，保持详情、PATCH changedItems、人工新增响应、确认快照/下载的字段与固定证据；继承/迁移轻量查询不得回退加载 displayEvidence。固定源码 context/search 可复用同一文件索引定位，继续校验制品 hash 和 500 行边界；不读取当前工作区替代固定源码。

授权在查询正文前执行，SQL 始终绑定 reportId，禁止通过 itemId/fileKey 跨报告读取。保持未知报告、无权访问、缺复核数据及历史只读的现有错误语义。新增内部诊断若需要展示，提供中英文说明；不增加前端必填字段或新接口。

### 7. 性能与质量门禁

采用 [verification-plan.md](verification-plan.md) 的同资源对照：至少 800 唯一条目、100 文件、未压缩 JSON 文本至少 38 MB（同时增加约 53 MB 用例）。保留证据真实性和定位唯一性，不能通过删正文、缩短字段、少返回条目或改统计口径达标。

在规定资源且无其他测试负载下，两个主请求各预热 1 次后顺序测量 10 次，p95 ≤2 秒且相较同数据旧实现中位数至少快 90%；冷启动首次请求 ≤5 秒，含 keyword/筛选和深页代表请求 p95 ≤3 秒。冷启动只重启独立应用，不冒称清空 OS/PostgreSQL 全部缓存。两接口同时读取 5 轮各请求 ≤5 秒。计时包含 HTTP 完整响应读取；附 SQL EXPLAIN ANALYZE/BUFFERS、行数、响应字节、进程内存和实际数据摘要。

时间门槛之外增加结构断言：文件树不调用重 items/manifest；列表分页前不从 DB 物化全部条目正文；展示证据不逐行解压报告；查询次数不随条目数线性增加。整体及完整受影响 Java 包和新增/复用自有脚本行/分支均至少90%，默认独立单测不能靠数据库条件测试补分；数据库/性能测试为额外证据。

## Risks / Trade-offs

- [派生投影占空间并增加写入] → 只保存必要检索/展示数据，不复制整份 manifest；状态计数现场聚合，记录实际投影大小和写入耗时。
- [排序/搜索迁移悄悄变义] → 用现有算法作为测试参照，验证字面字符、Unicode、空值、风险、平局及无效参数；不依赖数据库默认 locale。
- [历史补齐阻塞就绪或竞争写入] → 单执行协调、逐报告事务、版本围栏与进度记录，失败不开放不完整查询；上线耗时先在独立夹具测量。
- [并发读取混用版本] → 短一致性快照；不缓存无版本统计，不用长持锁读取串行化所有操作。
- [大页本身包含大量合法正文] → 保持 pageSize 上限200及原响应字段；性能基准声明页大小/正文大小，不承诺任意无限正文恒定时间。
- [环境噪声] → 记录资源和并发，基线/优化同数据同资源测量，超限先定位，不能提高门槛或删减样本冒充通过。

## Migration Plan

1. 新增可回退的派生结构/索引，默认不改变报告业务数据；补齐旧报告并验证完整性、启动协调和失败恢复。
2. 接入发布和全部相关写入点，切换两个 GET 查询，执行契约、权限、并发和性能回归。
3. 在独立本地 Compose 从旧库夹具升级和空库初始化各验证一次；不操作远程或现有部署数据。
4. 回滚应用时允许旧代码忽略新增投影，原报告事实仍可读（原性能问题可能恢复）；避免自动删除已存派生数据。再次升级先核对投影版本及可变事实一致性，不能仅凭 READY 标记信任旧版本运行期间的写入。

## Open Questions

无需要用户决定的产品语义。具体迁移编号、投影物理字段和查询索引在实施时按现有 schema 确定并写回验收记录；前端环境现场数据/资源未取得，不将本地指标当作其部署承诺。

## 实施细化

- 新增迁移编号0143，使用 report_item_query_projections/report_query_projection_state，投影schema版本1。公开正文提取器、回退说明目录或排序规则改变时，应同步升级schema版本并通过补齐验证。
- 查询投影触发器对条目变化标记失效；六个不参与投影的迁移追溯字段单独豁免。人工写入必须在项目锁后确认投影完整，防止旧应用期间的失效数据被单项更新误标为完整。
- 启动补齐使用InitializingBean；API通过ObjectProvider显式取得并等待工程自定义SpringLiquibase完成，不能仅依赖Boot数据库初始化检测注解。Worker禁用迁移时provider为空，沿用API迁移并健康后再启动Worker的部署顺序。每报告独立事务及项目锁；锁后复验READY，读取前后核对完整Draft（含版本、复核revision及migrationProjectionVersion）。没有复核草稿的历史报告不纳入补齐。
- 旧实现中位数基线每组至少3个预热后样本；最终优化版本仍每组预热1次、测10次，全部耗时及门槛不变。
