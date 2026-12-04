# 报告工作区查询兼容契约

这是拟实施的后端优化契约，接口路径和前端使用方式不变；源码路径相对 backend 根。性能变化不允许通过删字段、截短正文或改变业务口径实现。

| 入口 | 保持内容 | 后端读取边界 |
|---|---|---|
| GET `/api/reports/{reportId}/source-files` | parentKey、keyword、page=1、pageSize=50，pageSize最大200；items/page/pageSize/total/hasMore | 固定文件索引与计数，不读完整manifest、条目正文或源码制品 |
| GET `/api/reports/{reportId}/review-items` | page=1、pageSize=50、draftVersion、reviewState、origin、sourceType、findingKind、riskLevel、fileKey、keyword、sortBy、sortOrder | 先过滤/计数/排序/分页，再读本页正文和人工决定 |
| item详情、PATCH/POST响应、确认清单 | 现有原始/AI/人工/展示字段、审计、版本、幂等、确认语义 | 共用投影时不得丢字段或改固定证据来源 |
| source context/search | 文件所属报告、固定内容hash、不可读原因、context最多500行、原全文搜索规则 | 可复用文件索引定位，不加载整个报告manifest |

## 文件树

- 节点保持 fileKey/path/name/parentKey/kind/contextAvailable/reasonCode、findingCount/pendingReviewCount/toFixCount/excludedCount。
- 文件树仅限报告已知源码，包括零发现和不可读文件。目录计数是子树口径，文件计数按现有归属；依赖/未定位项仍在全局问题列表。
- keyword为空白时仅返回指定父级直接子节点；非空时按全部已知节点完整路径、大小写无关搜索，不把它改变为只搜当前目录。parentKey有效性仍先校验。
- 目录key算法、路径顺序、非法参数/非法parentKey现有错误不变。

## 复核列表

- 实际响应使用 `total` 和 `filteredSummary` 表示完整过滤集合，`draftSummary` 表示全局草稿；规格中的 filteredTotal/globalSummary 是语义名称，不新增或重命名响应字段。
- 保留 items、page、pageSize、hasMore、draftVersion、contextValid、writable、readOnlyReason、currentConfirmationId、previousConfirmationId、confirmationState 等现有字段。
- item保留 `originalSnapshot/originalEvidence`、`aiReview`、`manualDetails`、`displayEvidence/displayEvidenceOrigin`、`hasManualDecision`、风险/类型/位置等已有内容。
- sortBy现有六项 createdAt/path/line/riskLevel/reviewState/title，默认createdAt；sortOrder默认asc。主排序降序时平局ID仍升序。未知筛选值、null、空白及无效参数以现有行为为准，用基线测试固化，不能顺手改变验证策略。
- keyword trim后超过256按现有400拒绝，逐公开文本片段字面匹配；`%`/`_`/反斜杠不是通配符，不跨字段拼接命中。隐藏ID/hash/未知JSON字段不参与搜索。
- 同一响应内页、摘要、版本一致；后续请求若携带旧draftVersion仍返回409 REPORT_DRAFT_CONFLICT。历史只读标识与Context判定不改变。

## 权限及前端对接

无前端变更或新接口要求。沿用会话及项目权限、no-store和既有资源隐藏规则，优化不能以HTTP/进程全局缓存绕过授权。无权访问不会执行正文查询；历史读取不切换至latest源码。新增内部状态不作为前端必需参数。

联调夹具需覆盖根/子目录、零发现/不可读文件、仅正文命中、字面特殊字符、空页、平局排序、人工处置后搜索/计数变化、并发版本冲突、历史与跨用户访问。纯假身份JSON片段放在 `src/test/fixtures/`，实际本地数据和性能报告存于根忽略目录；不能嵌入前端同事的真实业务数据。

联调节选见 `src/test/fixtures/report_query_contract.json`；800条生成器见 `src/test/fixtures/report_query_fixture.py`。派生投影未就绪时返回503 REPORT_QUERY_PROJECTION_UNAVAILABLE，中英文说明在message/details.messageEn中，不在GET内补齐。
