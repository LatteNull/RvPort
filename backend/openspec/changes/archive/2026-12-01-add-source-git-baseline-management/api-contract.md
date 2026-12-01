# 源码 Git 基线接口契约

状态：实施中的接口契约；新增接口已接入后端，最终验收状态以 tasks.md 和 implementation-notes.md 为准。既有路径保持原授权、CSRF、响应 envelope 和分页风格，下面 JSON 只展示业务数据。源码管理不展示 diff；独立代码查询供 AI 修复代码框使用，本轮不修改前端。

## 1. 通用约束

- 所有 HTTP 接口先验证登录、项目访问及既有写权限；从 session 确定 actor，不允许请求覆盖 actor、owner、来源或内部目录。资源按 project+resource 联合查找，未知/跨项目对象沿用现有不泄露资源存在性的错误策略。
- 写请求遵守现有 CSRF，新增初始化、会话创建/保存/放弃、确认和链恢复均要求 `Idempotency-Key`；键作用域为项目+actor+操作，规范化请求摘要包括目标资源。相同键同体重放原响应，异体返回 409；并发通过唯一约束和 CAS 处理。会话不存在或租约过期仍不能借重试执行新操作，已完成操作的合法重放除外。
- Git SHA 为本仓库实际对象格式的完整十六进制 ID，不能接受缩写、HEAD、branch、`..`、`^` 或任意 revision 表达式。只查询本项目已登记且可见的提交，包含被保存会话引用的历史提交。私有候选对象不可通过公开查询探测。
- 所有新业务说明提供 `message/messageEn`、`summary/summaryEn` 或 `reason/reasonEn`；状态枚举和 reasonCode 稳定，用户自写说明不伪造机器翻译。
- JSON 未声明字段、非法枚举/范围/路径返回 400。限制超标返回 413 或明确的分页截断事实，不能误报成功空数据。
- `workspaceVersion` 用于乐观并发，`baselineGeneration` 用于基线身份；两者不能互换。历史查询不依赖当前 READY，始终以固定提交/revision 查询。

## 2. 路由与用途

以下新增路径统一以 `/api/projects/{projectId}` 开头。

| 方法及后缀 | 用途及关键返回 |
|---|---|
| GET `/source-workspace` | initial/baseline/head、状态、动作资格、当前链摘要，无代码/diff |
| POST `/source-workspace/initialize` | 旧项目从当前固定 revision 显式初始化；新项目通过首次导入初始化 |
| GET `/source-workspace/commits` | 从初始导入起的平台提交历史、来源与基线标记，游标分页 |
| POST `/source-workspace/baseline-confirmations` | 只确认当前最新提交，返回 confirmation、workspace、可空 chain |
| GET `/source-workspace/analysis-chains/{chainId}` | 链身份、状态、各任务/运行 ID、错误与可恢复性 |
| POST `/source-workspace/analysis-chains/{chainId}/resume` | 原确认者恢复失败/暂时阻塞链，保持原输入和 actor |
| POST `/source-workspace/repair-sessions` | 创建人工会话，锁定 expected head/version；AI 使用内部端口 |
| POST `/source-workspace/repair-sessions/{sessionId}/commits` | 单次提交文件操作集合，产生一个人工修复 commit，结束会话 |
| POST `/source-workspace/repair-sessions/{sessionId}/abort` | 放弃未发布候选，保留既有提交 |
| GET `/source-workspace/commits/{commit}/files` | 固定提交文件树，分页，返回不透明 fileKey 与 hash |
| GET `/source-workspace/commits/{commit}/files/{fileKey}/context` | 固定文件分段源码，`startLine` 从 1 开始，`lineCount` 默认 200、最大 500 |
| GET `/source-workspace/diff` | 明确 `baseCommit`/`targetCommit` 的差异文件摘要，分页，不自动选 latest |
| GET `/source-workspace/diff/{diffFileKey}` | 同一提交对指定文件的差异块分页，明确二进制、截断和不可读 |

首版会话在一次人工保存后结束；没有公开“任意执行 Git”“强制覆盖 head”“自动强推”或更改服务器目录接口。刷新恢复会话可由 workspace 返回当前用户可见的 sessionId、状态及到期时间，不泄露其他用户租约凭据。异常恢复由后端恢复器负责，不能借 abort 删除已登记提交。

既有上传/Git 同步路径复用：首次成功导入自动建立 initial=baseline=head；已有工作区省略 activate 或 false 仅发布候选，true 在写入/排队前拒绝。旧 `/sources/{revision}/activate` 不再切换版本，返回新确认指引。`GET /sources` 继续区分 active 和候选。原 `/source/compare/latest` 为问题比较兼容接口，不承载 Git diff。

## 3. 工作区与示意图状态

```json
{
  "state": "BASELINE_PENDING",
  "workspaceVersion": 7,
  "baselineGeneration": 1,
  "initialCommit": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
  "baselineCommit": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
  "headCommit": "cccccccccccccccccccccccccccccccccccccccc",
  "baselineRevisionId": "11111111-1111-4111-8111-111111111111",
  "headRevisionId": "33333333-3333-4333-8333-333333333333",
  "hasPendingBaseline": true,
  "pendingCommitCount": 2,
  "canConfirmBaseline": true,
  "canStartAnalysis": false,
  "canGenerateReport": false,
  "reasonCode": "SOURCE_BASELINE_PENDING",
  "reason": "有新提交尚未设为分析基线，请先确认最新提交。",
  "reasonEn": "New commits await baseline confirmation. Confirm the latest commit first."
}
```

SHA 和 UUID 为文档占位夹具，不代表真实提交；验收时由容器内 Git 生成并替换。commits 按服务器提交登记顺序倒序，包含完整 SHA、父 SHA、revision、来源、actor 摘要、时间、说明、isInitial/isBaseline/isHead；初始导入的上游更早历史不计入平台修复列表。初始 A、AI 修复 B、人工修复 C 时，源码管理展示两条待确认提交，代码框可单独比较 A→B、B→C、A→C；确认 C 后这些比较对仍不变。

无 workspace 返回 UNINITIALIZED，提交字段可空。EDITING 返回 session 概要及 hasPendingBaseline；未保存工作区不显示可确认。RECOVERY_REQUIRED 返回原因及恢复状态，不把脏文件算作新提交。overview 增量携带 sourceWorkspace；历史报告仍返回其固定 revision，并明确与 head/baseline 的关系。

`analysisChain` 为当前 `baselineGeneration` 的自动链摘要：`chainId/confirmationId/actorId/version/status/reasonCode`，没有链时为 null。只提供公开字段，不包含个人模型配置或任务输入快照；详细步骤和恢复资格通过链查询接口取得。确认 NONE 后不沿用上一代链摘要。

部署、后续构建验证和自动化测试仍可使用历史已确认的固定 revision；当前存在候选提交不使已经确认的历史验证身份失效。请求显式指定受管理但尚未确认的候选 revision 时，创建及执行复检均返回 `409 SOURCE_VALIDATION_BASELINE_REQUIRED`，不能借显式参数执行候选远程验证。旧项目尚未托管的固定历史 revision 保留原验证语义。自动化测试仍须满足对应成功构建验证等既有条件。

提交列表默认 20、上限 100；游标绑定项目、查询和首次请求 head/version，后续新提交不插入原分页快照。非法/不匹配游标返回 400，过期游标返回 409 并要求刷新。计数为数据库事实，不在 overview 遍历仓库。

## 4. 初始化与基线确认

旧项目 initialize 接收 `expectedSourceRevisionId`，必须是当前固定 revision；缺失源码或物化失败返回错误，不切换旧记录。初始化新托管 revision 和基线，保留旧身份与历史；固定 Git 来源保留可验证原 commit，ARCHIVE 建新仓库。初始化仅 NONE，不访问用户远端，不运行分析。

确认请求：

```json
{
  "expectedHeadCommit": "cccccccccccccccccccccccccccccccccccccccc",
  "expectedBaselineCommit": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
  "expectedWorkspaceVersion": 7,
  "afterConfirm": "KB_AI_ENHANCED",
  "scanOptions": {
    "language": "cpp",
    "sourceArch": "x86_64",
    "ruleVersion": null,
    "excludePaths": []
  }
}
```

`afterConfirm` 必须为 NONE、KB_STANDARD、KB_AI_ENHANCED；页面初始选择 NONE，HTTP 请求仍必须显式提供。只有 clean BASELINE_PENDING 可确认，必须同时匹配三个 expected 字段。NONE 不接收 scanOptions；自动模式的 scanOptions 复用 KbScanRequest 中 ruleVersion/language/sourceArch/scanScope/excludePaths，禁止另传 sourceRevisionId。语言/架构枚举沿用已实现契约，示例值在联调夹具中按真实项目配置替换。

默认解析沿用 KbScanService：language 使用有效 KB 服务默认值（当前 c,cpp），规范化为有效语言集合；sourceArch 使用有效默认值（当前 x86）及既有别名归一化，不能假设存在项目级默认配置。ruleVersion 使用当前有效规则配置；scanScope 沿用 KB 范围结构 mode/paths；excludePaths 默认空。OpenAPI 列明有效枚举、规范化结果及默认来源，缺少可用默认则拒绝，不借用他人 latest。确认响应冻结解析后的语言集合、源架构及规则/范围身份。

返回 201：不可变 confirmationId、旧新 revision/commit、generation、actor、afterConfirm、解析参数、workspace、可空 chainId。原键重放返回同一结果，不再发事件或建任务。全新键重复确认 READY 的基线返回 409 BASELINE_ALREADY_CURRENT。配置校验失败不移动基线；选择 AI 模式校验当前触发者 REPORT_AI_REVIEW 配置，配置可用不代表执行必然成功，不要求旧兼容测试结论作为配置成功条件。

## 5. 人工保存与 AI 集成

人工创建会话请求：`expectedHeadCommit`、`expectedWorkspaceVersion`、可选 `confirmationId`。关联清单时验证它属于当前基线和报告、确认有效；不关联的通用编辑允许，但不能宣称清单问题已解决。只有当前 actor 可操作人工会话，项目管理员不自动接管他人未发布修改。返回 sessionId、baseCommit、workspaceVersion、expiresAt；客户端不获取服务器路径。

人工保存请求：`expectedHeadCommit`、`expectedWorkspaceVersion`、`summary`、可选 `summaryEn`、`operations[]`。操作仅允许 UPSERT/DELETE，使用仓库相对路径；UPSERT 带 UTF-8 content，既有文件操作带 expectedContentHash，新文件声明 expectedAbsent=true。一次保存最多 100 个文件，单文件文本最多 2 MiB，总内容最多 8 MiB；二进制在线保存首版不支持，可使用既有安全上传流程。删除不存在文件、hash 冲突、重复目标路径、越界符号链接、绝对路径、`..` 和 `.git` 路径均拒绝整个保存，不部分落库。文件移动可显式 DELETE+UPSERT。

人工 commit 为 expectedHead 的单父提交，平台记录 actor 和 MANUAL_REPAIR 来源；无内容变化返回 200 NO_CHANGES、结束会话，不创建 revision/提交事件。成功返回 201 commit 摘要和 BASELINE_PENDING 工作区；不自动激活，不自动执行分析。

AI 集成是后端内部 Java 端口，不是新增匿名 HTTP：

| 操作 | 输入身份及行为 |
|---|---|
| beginAiRepair | TaskExecutionContext、expectedHead、reportInputIdentity；固定有效报告/条目投影/源码，派生 actor/project/attempt，生成运行空间与项目租约；不要求确认清单 |
| publishAiRepair | 同一上下文、sessionId、validatedRunResult、operationId；校验租约、运行 base/result commit 与 source 子树、结果/制品版本；转换成项目单父提交并 CAS 发布 |
| abortRepair | 同一上下文/会话，释放未发布候选；已发布事实不可撤销 |

租约沿用任务心跳，崩溃/取消围栏隔离旧 attempt。运行 SHA 与项目 SHA 不要求祖先关系；运行 history 保留 marker，项目 commits 每个有效结果最多一条 AI_REPAIR（回滚为 AI_REVERT）。响应增量 publication 含 state、operationId、runResultVersion、projectBaseCommit、projectCommit、sourceRevisionId、runBaseCommit、runResultCommit、sourceTreeHash；NO_CHANGES 的项目 commit 指向既有 head，不生成空提交。内部路径/句柄不公开。

现有 AI 创建/执行流程必须实际调用上述端口。输入沿用当前报告全部可投影 SCANNER 条目，MANUAL 跳过并记录原因，不按复核状态或确认清单筛选。创建要求 READY、持久报告上下文与当前身份一致且可投影数大于零；执行冻结条目ID/投影摘要和个人 AI_MIGRATION。仅 publishState=CURRENT 但已 STALE 必须拒绝。已有人工修复确认清单及推荐规则不因此改变。

复用 `POST /api/ai-migrations/{runId}/rollback`，保持 working-tree/commit(soft)/hard 类型。新增 expectedProjectHeadCommit、expectedWorkspaceVersion、Idempotency-Key；已发布运行缺少这些字段返回400，head不等于其最后发布映射返回409 SOURCE_WORKSPACE_CHANGED，活动运行/写租约冲突返回409。hard 将目标 source 树发布为向前提交，不 reset 项目历史、不移动基线；无源码差异不发提交事件。soft/working-tree 只改变运行视图，响应明确 runViewVersion 与 effectivePublicationVersion，不更新项目有效迁移状态。回滚返回操作恢复状态、版本化制品引用及可空 publication；中断恢复不得把 PREPARING 当成功。history/repo-file 保留既有路径并标注运行提交身份及可空项目映射，禁止混用两类 SHA。

## 6. 固定源码及 diff

文件树和 context 沿用报告固定源码路径校验、权限和不可读语义，按登记 SHA 导出精确 blob，ARCHIVE 后续修复不能回读最初压缩包。文件编码不可识别、二进制或对象缺失返回明确原因；行号是该固定版本绝对行号。

diff 文件摘要含 base/target、old/newPath、old/newBlobHash、changeType（ADDED/MODIFIED/DELETED/RENAMED）、binary、contentAvailable、reasonCode。相同 blob 的重命名按排序后的一对一确定匹配；其余删除/新增。文件详情含 old/new 行号和块、nextCursor、truncated、reason。空且完整才表示无差异，截断与不可读取不能等同于零变化。

文件树/diff 摘要默认 100、最大 500 条；差异正文每页最多 2000 行且不超过 1 MiB，单文件解析最多 2 MiB，总 diff 计算需有 30 秒超时/资源上限。超限返回明确诊断，不继续无界读取。游标及 diffFileKey 绑定提交对、项目和查询，版本变化不重解释旧 key。禁用外部 diff/textconv 和仓库配置执行。响应没有源码管理展示 diff 的职责约定。

## 7. 自动任务链及错误

链返回 confirmationId、sourceRevisionId、headCommit、baselineGeneration、actor 摘要、模式、冻结参数、status、KB/report 的 taskId/runId、reasonCode/message/messageEn、canResume。NONE 的 chain 为 null。取消/失败必须落到可解释终态，不能永远等待。KB 合法零问题继续；KB 无合法发布不建报告；AI 失败不自动改普通模式。临时编辑导致 BLOCKED，恢复同一身份后可继续；新提交、基线变更或较新人工报告/草稿冲突导致 SUPERSEDED，不恢复。

resume 要求 expectedChainVersion 和幂等键，仅原 actor 且现有项目权限有效者可调用。自动重试和恢复始终使用原触发者个人配置作用域，沿用配置恢复规则，缺失/禁用则明确阻塞，不改用 admin。其他授权用户可以创建自己的独立任务。链任务唯一键为 chainId+step，有效任务唯一；报告输入在建报告步骤时冻结，必须包含本链 KB，并可包含同基线其他当前有效来源。

确认时另存 reportGuard（项目报告生成序号、当前报告、草稿及 migrationProjectionVersion）；生成和发布均比较，独立报告/人工修改/迁移投影回写不能被旧链覆盖。临时编辑放弃后 workspaceVersion 增加，但固定 head/base/generation、配置及 reportGuard 未变时可恢复 BLOCKED 链。

| HTTP | 新增业务错误码 | 含义 |
|---|---|---|
| 400 | SOURCE_REQUEST_INVALID | 未声明字段、非法枚举/路径/SHA/游标 |
| 409 | SOURCE_WORKSPACE_UNINITIALIZED | 先初始化受管理基线 |
| 409 | SOURCE_BASELINE_PENDING | 新提交尚未确认，扫描/报告禁止 |
| 409 | SOURCE_WORKSPACE_EDITING | 有有效写会话 |
| 409 | SOURCE_WORKSPACE_RECOVERY_REQUIRED | 必须恢复一致性 |
| 409 | SOURCE_WORKSPACE_CHANGED | expected head/base/version 不匹配 |
| 409 | SOURCE_BASELINE_CONFIRMATION_REQUIRED | 旧 activate 或后续 activate=true 不再支持 |
| 409 | BASELINE_ALREADY_CURRENT | 无新提交可确认 |
| 409 | SOURCE_IMPORT_DIVERGED | 非快进导入 |
| 409 | SOURCE_REPAIR_LEASE_LOST | 会话/任务租约或 attempt 失效 |
| 409 | SOURCE_INPUT_SUPERSEDED | 排队或恢复时输入已过期 |
| 409 | SOURCE_IDEMPOTENCY_CONFLICT | 同幂等键不同请求 |
| 400 | SOURCE_ARCHIVE_GIT_METADATA_UNSUPPORTED | 上传包携带 .git 元数据 |
| 422 | SOURCE_OBJECT_UNSUPPORTED | 不支持的外部对象/文件类型，不发布残缺源码 |
| 413 | SOURCE_PAYLOAD_TOO_LARGE | 写入内容超限 |

既有未登录、项目权限、模型未配置、源码不可读和分析配置错误码继续沿用；不能用 500 代替预期状态。任务终态可携带相同稳定 reasonCode，不把 HTTP 状态当任务生命周期。

## 8. 报告 readiness 性能修复契约

既有 `GET /api/projects/{projectId}/reports/evaluation/readiness` 的路径、授权、响应字段和错误语义保持兼容；候选数、继承排除数、实际 AI 输入数、模型配置资格及基线门禁仍返回完整事实。input-preview 与报告创建使用同一轻量继承投影，不能仅优化 readiness 造成预览/实际生成不同。

此项为后端内部查询修复，不新增客户端参数，不提高前端30秒超时，不省略候选或绕过人工继承判断。复核列表/详情/确认清单/导出的 displayEvidence 和 displayEvidenceOrigin 不删减。无当前报告、零条目、历史不匹配和权限失败仍沿用既有行为。性能数据和大快照夹具验收见 verification-plan，不将数据库单条SQL耗时等同整个HTTP耗时。

AiMigrationReportSource 资格/创建/执行复检也纳入轻量查询。继承项增加 migrationState、migrationRunId、迁移投影版本及生效发布身份；迁移输入使用独立投影保留 scannerFindingId、报告项ID、定位及所需原始证据，不提取 displayEvidence。计数不加载完整明细；字段映射见设计第8节，新增字段不能依赖展示 mapper 隐式补算。

报告 readiness 保留第五类 AI_MIGRATION_RESULT；增量标明 inputSourceRevisionId、resultSourceRevisionId、projectBaseCommit、projectResultCommit、resultVersion、migrationProjectionVersion 和 relation（INPUT_BASELINE/RESULT_PROVENANCE）。available 以固定身份/已协调版本判定，candidateCount 不计迁移摘要为新缺陷；其他祖先结果只作为历史。新基线可展示结果来源追溯，但不继承旧源码迁移状态扣减新扫描风险。selectionToken/Context 包含这些身份；pending 时来源信息可读但 canGenerate 仍为 false。

## 9. Agent 文件协议及资源诊断

报告AI复核使用沙箱内 `report-ai-review.v2`，后端提供批次manifest、分页条目摘要、detailRef/analysisRef、固定源码索引及有界读取适配器。此接口是Agent执行文件契约，不新增浏览器证据下载服务或Compose服务。原始证据保留完整，超长字段只缩略导航展示；内容读取返回ref、片段序号/原始位置、hash、完整长度、nextCursor和hasMore，游标只能解析本任务本批授权内容。源码引用保持固定文件hash与绝对行区间，AI结果的evidenceRefs仍须属于本条目。

默认分批32条，索引页和读取输出分别最多64KiB；原始单项超过256KiB或总量超过16MiB不直接失败。实际物化配额默认1GiB、条数10000、每批输出32MiB、累计活跃执行7200秒，单批继续遵守个人模型maxRuntimeSeconds；按设计冻结有效配置，不能由客户端指定更高预算。物化统计计入临时和输出预留空间，共享证据只计实际存储，不能以重复展开后的虚高估算拒绝。读返回封装也计入字节限制。

实施读取入口为 `java -jar input/reader.jar REF [BYTE_CURSOR] [SOURCE_START_LINE] [SOURCE_END_LINE]`。manifest 返回 `indexFiles` 和 `sourceIndexFiles`；读取器只接受当前批次 registry 的引用，不接受路径。JSON 文档内容以 `content` 字符串分页，按序拼接后解析；源码游标为所选起始行之后的字节偏移，行区间最多 500 行。返回 `ref/hash/totalBytes/offset/absoluteOffset/startLine/endLine/nextCursor/hasMore/content`，不可用引用返回固定错误，不回显路径。工作区索引另外保存固定 4096 字节块摘要，避免逐页重新读取整个大证据对象。

后端配置前缀为 `rvport.report-ai-review`，对应属性为 `max-batch-items`、`max-index-page-bytes`、`max-read-bytes`、`max-total-items`、`max-workspace-bytes`、`max-batch-output-bytes`、`max-active-seconds`，可降低但不能高于上述首版上限。输出 JSON 行另有 1Mi 字符和 64 层解析深度限制，工作区最多 200000 个文件；这些限制不截断候选。执行期每 250ms 检查实际磁盘增长（包含 .runtime），超限中断并等待进程树清理，诊断中的 AT_LEAST 表示检测时的下界，不承诺文件系统硬配额。

累计预算按 task 持久化，在实际执行前预占本批上限；有进程诊断时只按 executionMs 结算，Codex 代理排队未启动执行的情况为 0。执行异常且无法取得精确时长时采用本次调用的保守耗时；失去 attempt 或进程崩溃保留预占量，后续恢复不能重置预算。正常结算只释放本次未使用的量，不能释放其他 attempt 的消费。

readiness增量提供 `inputBudget`：status为UNKNOWN/WITHIN_LIMIT/EXCEEDED，含basis（已有统计版本/固定输入身份）、已知的items/materializedBytes、限制摘要；未知值为null，不伪造0。WITHIN_LIMIT只代表已有统计对应维度未超限，仍需Worker执行检查；已知超限追加EXECUTION类aiBlocker并使canGenerateAi=false，不改变aiConfigurationReady或canGenerateStandard。不得为了预检读取完整报告manifest，统计过期按UNKNOWN处理。

任务详情与报告失败摘要增量携带安全diagnostics（缺少对应维度时为null），保留原有errorCode/message等兼容字段：

| 字段 | 语义 |
|---|---|
| phase | PLAN / MATERIALIZE / READ / EXECUTE / VALIDATE_OUTPUT |
| limitKind | ITEM_COUNT / WORKSPACE_BYTES / READ_BYTES / OUTPUT_BYTES / ACTIVE_SECONDS等真实限制维度 |
| actual / limit / unit | 实际值、固定限制、BYTES/ITEMS/SECONDS；actualRelation为EXACT或AT_LEAST |
| itemId / sourceRunId / batchIndex | 适用的条目、来源和批次身份，非业务正文 |
| totalItems / validatedItems / validatedBatches | 固定分母与已验证进度 |
| planDigest / retryable | 计划身份及服务端可信重试分类 |
| recoveryAction / message / messageEn | 具体恢复建议及双语说明，不自动切换模式 |

输入条数/物化配额超限继续使用 `REPORT_AI_REVIEW_INPUT_TOO_LARGE`，必须配limitKind明确区分，不再表示256KiB/16MiB旧阈值；输出超限使用 `REPORT_AI_OUTPUT_LIMIT_EXCEEDED`，任务累计预算耗尽使用 `REPORT_AI_BUDGET_EXHAUSTED`，输入结构非法沿用 `REPORT_AI_REVIEW_INPUT_INVALID`，固定对象hash不符沿用相应完整性错误。上述确定性错误均retryable=false，Worker/重投不能重新运行已失败任务。普通单批模型超时仍为执行错误，可在剩余累计预算及attempt范围内重试未完成批；不把超时、截断或技术故障当作INSUFFICIENT_EVIDENCE。

已知配额不满足的创建请求返回409和上述诊断，无任务副作用；执行时才发现则任务失败且保留诊断。旧报告STALE、currentReport为空、当前修复清单不可用仍由真实Context决定；生成失败不能回填旧报告为当前结果。STANDARD可由用户另行选择，后端不自动降级。所有这些约定仅为后端实现及后续联调，不修改前端。

## 10. 项目 SSE 对接

复用 `GET /api/projects/{projectId}/task-events`，保留 afterEventId 优先于 Last-Event-ID、鉴权和事件格式；新增类型使用原 envelope，不另建连接。

source 扩展载荷至少包含 workspaceVersion、baselineGeneration、baselineCommit、headCommit、baselineRevisionId、headRevisionId、state；提交事件可含 previousHeadCommit、发布提交数量、sessionId、origin，基线事件含 previousBaselineCommit、confirmationId、chainId。actor 只返回安全摘要，人工 taskId/taskType 可空。事件包含 messageEn，禁止代码、token、Git凭据和内部路径。

初次建立与确认基线写 `source.baseline.updated` 及既有 `project.context.changed`；候选发布写 `source.commit.updated`，编辑/恢复/放弃写 `source.workspace.updated`。同一发布附带最终工作区状态，不要求重复写 workspace 事件。轻量 context 事件若通知候选变更，changedFields 只能表达 sourceWorkspace/readiness，不得宣称 active revision 已切换。

客户端按 eventId 去重、按 workspaceVersion 忽略旧快照，再重读事实接口；源码管理刷新摘要/历史，AI 代码框保持用户明确选择的比较提交对。广播失败从数据库重放，恰好一次只约束业务登记，不承诺网络只投递一次。
