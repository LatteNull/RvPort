## Context

本 change 位于 backend 独立 OpenSpec 根，承接已归档的源码独立分析、个人模型配置、报告复核和主线推荐能力。所有文件定位均相对 backend 根；根项目、frontend 和工具的 OpenSpec 不在本轮修改范围。

现状与接入点：

- `src/main/java/cn/rvport/backend/source/SourceService.java`：压缩包导入及 activate 可直接切换活动 revision；没有持久工作区、修复提交或待确认状态。
- `source/runtime/ProcessGitClientAdapter.java`（完整前缀同上）：已记录实际 checkout SHA；每次同步是独立目录，不是持续修复的受管理提交线。
- `report/review/ReportSourceMaterializer.java`：Git 使用固定提交，ARCHIVE 仍重新提取原包。`ReportSourceSnapshotService` 按 revision 缓存 manifest，不能在同一 revision 下改写内容。
- `analysis/SourceAnalysisPlanService.java`：已固定源码摘要、语言/架构、工具等输入，KB 和专项主流程可复用；部署、代码上下文及兼容读取仍需逐条审计工作目录访问。
- `workflow/ProjectContextService.java`：当前 Context 使用活动 revision 和环境版本；新基线必须推动新的活动 revision。
- `task/TaskEventService.java`：已支持数据库事件、事务提交后广播、项目游标和跨实例通知，新增源码语义不另建 SSE 基础设施。
- 本次校准基于本地 dev 的 PR #31 合并版本 `52c36d2`。`AiMigrationRuntimeService`、`AiMigrationAgentRuntime`、`MigrationRepoService`、`AiMigrationHistoryService` 已有迁移执行、运行级 Git、marker、历史与回滚能力；本轮接入真实流程，不能只交付未被调用的端口。
- `AiMigrationReportSource` 已读取当前报告全部可投影扫描条目；`ReportInputSelectionPolicy` 已有第五类 `AI_MIGRATION_RESULT`；`ReviewSnapshotFactory` 已读取旧扫描项的 migrationState/migrationRunId。以下设计明确协调这三项变化。

用户已确认：源码管理不展示 diff；AI 修复代码框自行选择比较版本；修复不自动推进基线；待确认提交同时阻止四类扫描和报告生成；确认时选择仅设置、扫描后普通报告、扫描后 AI 增强报告。

## Goals / Non-Goals

**Goals:**

- 统一两类导入的受管理提交身份，分离初始提交、分析基线与最新提交，保持历史只读和固定源码。
- 提供人工保存与 AI Worker 共用的提交发布端口、权限及并发边界，更新事件与登记事实一致。
- 在所有写入口和运行阶段执行相同的源码门禁，确认后可恢复地推进 KB→报告链。
- 提供可直接联调的接口、错误码、SSE、状态矩阵和测试计划。

**Non-Goals:**

- 不修改前端或绘制实现页面，不在源码管理增加代码编辑器或 diff 页面。
- 不重新实现 AI 修复算法；接入已有迁移创建、执行、重试、终态、历史及回滚流程。报告 AI 复核文件协议按第9节调整，两个执行协议不混用。
- 不自动 push、force-push、rebase 用户远程分支，不实现远程合并冲突编辑器。
- 不更改扫描器工具源码，不新增 x86 硬前置，不伪造修复验证成功。
- 不清空已有业务数据，不执行任何远程操作；历史数据初始化只在独立本地资源演练。

## Decisions

### 1. 工作区与不可变源码版本分离

每项目一个受管理 workspace。数据库为已发布 head 的事实来源，Git 仅保存对象及受控 refs；不把任意工作目录的 HEAD 当作 API 真相。

建议数据结构（表名可按现有命名落实，语义必须保留）：

| 实体 | 关键字段与约束 |
|---|---|
| source_workspaces | projectId 唯一、originType、initialCommit、baselineRevisionId、baselineCommit、headCommit、state、version、baselineGeneration；私有 repository 路径不对外 |
| source_commit_records | workspaceId+commit SHA 唯一、父提交、tree SHA、revisionId、来源 IMPORT/AI_REPAIR/AI_REVERT/MANUAL_REPAIR、actor、任务/会话、时间、双语说明 |
| source_repair_sessions | workspace、expectedHead、leaseTokenHash、leaseGeneration、任务 attempt/actor、会话状态、operationId、暂存对象身份 |
| source_baseline_confirmations | 不可变 old/new revision 与 commit、generation、mode、actor、幂等键及请求摘要 |
| source_baseline_analysis_chains | confirmationId 唯一、固定身份、mode、actor、KB/报告 task 与 run ID、阶段、错误、恢复信息 |

每个对外登记的源码提交对应新的不可变 sourceRevisionId；当前活动 revision 只指向确认基线，候选 revision 不自动 active。SHA 相同的重复登记复用原身份；不会在原 revision 上替换 gitCommit、内容摘要或 manifest。来源类型保留 Git/ARCHIVE，新增受管理绑定决定读取方式，不用伪造来源类型解决物化问题。

初始提交始终固定；baselineGeneration 仅初始化/确认时递增，workspace.version 每次状态变更递增。代码 diff 和会话历史用明确的 SHA 对，禁止查询时重算成“当前基线与 latest”。相比只有一个 active 指针，本方案能在修复后保留旧基线；相比直接复用可变目录，能可靠恢复历史结果。

### 2. Git 存储、导入及原始字节

- 首次 Git 导入固定成功获取的指定分支 tip；若现有请求明确指定 commit，则固定该实际 commit。不能在之后执行时追随远端 latest。保留原 SHA 和 tree，建立平台管理 ref，不向远程写入。
- 首次压缩包解包后建立新的平台仓库，生成初始 commit。上传包内 `.git` 元数据拒绝为 `SOURCE_ARCHIVE_GIT_METADATA_UNSUPPORTED`，不复用其配置/hooks。首次导入成功才同时发布 initial=baseline=head，不默认创建分析任务。
- 后续压缩包导入将安全解包后的文件树作为对当前 head 的新提交，记录删除；后续 Git 同步仅允许目标为当前 head 的后代，非快进返回 `SOURCE_IMPORT_DIVERGED`，不隐式丢弃本地修复或合并。相同 tree/提交返回 NO_CHANGES，不生成空提交或推进基线。
- 沿用已有来源类型锁定。已有 workspace 的 `activate=true` 导入请求拒绝为 `SOURCE_BASELINE_CONFIRMATION_REQUIRED`；省略/false 只发布候选。旧 activate 入口统一拒绝并提示新确认接口，不能历史回退或绕过 expectedHead/模式/幂等校验。
- 禁止执行仓库提供的 hooks/filter/smudge/外部 diff/textconv、任意命令或远程推送。平台控制 identity、Git 配置和参数；不随意重写代码换行或文件内容。保留所支持文件模式；gitlink/submodule、LFS 外部对象及不支持的特殊文件要明确诊断，不能默默生成不完整基线。
- 基线快照按固定 commit/tree 导出，不能因为 `.gitattributes export-ignore/export-subst` 改变内容；优先使用受控对象读取/ls-tree 与 blob 提取而非受仓库属性影响的默认 archive。逐文件 hash 与 manifest 对齐，子模块和符号链接继续遵守受控源码策略。

### 3. 状态与执行门禁

| state | 条件 | 允许操作 |
|---|---|---|
| UNINITIALIZED | 无受管理工作区 | 初始化/导入、历史读取 |
| READY | clean，已发布 head=baseline，无写入会话 | 各分析按原 readiness 执行、报告生成、开启修复 |
| EDITING | 有有效写会话，head 可等于或领先 baseline | 该会话编辑/发布/放弃、固定历史读取 |
| BASELINE_PENDING | clean，已发布 head≠baseline | 人工继续编辑、历史读取、确认最新基线；禁止用旧报告新建 AI 迁移 |
| RECOVERY_REQUIRED | 非受控脏文件、对象/ref/登记不一致、需恢复的发布操作 | 历史读取、恢复操作；禁止确认和新分析 |

工作区状态和提交差异分开返回：EDITING 时也可能 hasPendingBaseline=true。未保存文件不是新提交，不显示“可确认新基线”。会话放弃且无发布时按已有 head/baseline 恢复 READY 或 BASELINE_PENDING。

统一 SourceBaselineEligibility 服务供 KB、内存序、浮点、依赖分析和普通/AI 报告使用。创建时锁定项目工作区并检查；Worker 领取、自动重试、生成链推进、发布当前结果时再次检查，显式传历史 revision 不能绕过。历史 GET/下载不受写门禁影响。仅增加源码稳定性条件，原工具、语言、架构、环境和依赖分析 x86 要求继续有效。

已开始的任务始终读取自己的不可变源码，不强杀；若提交/基线身份已变，完成结果可作为原版本历史记录保存，不能自动成为最新代码的当前结果或启动后续链。尚未开始的过期任务明确终止/标记输入已过期，不无限重试。暂时 EDITING 而尚未发布新提交的链可标为 BLOCKED，只有完全相同身份恢复 READY 后才允许恢复。

baseline 未变时旧报告仍描述旧基线，允许阅读；已有 AI 会话只消费自己冻结的报告条目和输入快照。响应须同时表达 hasPendingBaseline，不能暗示报告覆盖新 head。新建 AI 迁移要求 READY 和真实有效、源码匹配的当前报告；不能仅因 publishState=CURRENT 就接受 STALE 报告。baseline 推进后，旧报告/确认按现有 Context 规则历史只读，不跨源码复制人工决定。

### 4. 人工保存和 AI 发布共用一个事务边界

写会话以 expectedHead 和 workspaceVersion 获取独占租约，在独立候选 worktree 编辑，不修改任何已发布快照。人工保存 HTTP 接受有上限的文件操作集合；AI Worker 内部端口接收平台登记 worktree 中的结果 commit。浏览器不能指定 actor、AI 来源或服务器路径；来源由调用适配器确定。

沿用 PR #31：AI 迁移消费当前有效报告全部可投影 SCANNER 条目（仍保留既有不可迁移事实过滤、solver 映射和去重，适配数与最终数分别记录），不按 TO_FIX/排除/待复核状态筛选，不新增确认清单前置；MANUAL 或缺 scannerFindingId 的条目跳过并记录原因。报告条目ID、scannerFindingId 和 sourceFindingIds 映射必须固定并验证唯一性。人工保存可选关联有效确认清单；手动提交最终清单和既有人工修复推荐规则不变。迁移成功与保存提交都不等于构建/测试验证成功。导入同样占用受控写资格。

AI 端口契约：`beginAiRepair(TaskExecutionContext, expectedHead, reportInputIdentity)`、`publishAiRepair(TaskExecutionContext, sessionId, validatedRunResult, operationId)`、`abortRepair(...)`。reportInputIdentity 固定 reportId、持久报告 contextHash、条目投影摘要/版本和源码身份；validatedRunResult 固定 runId、运行仓库 base/result commit、source 子树 hash 和校验后的结果/制品版本。project、actor、attempt、租约由真实上下文派生；迁移使用个人 AI_MIGRATION，后续报告使用 REPORT_AI_REVIEW。接入 AiMigrationService、AiMigrationReportSource、AiMigrationRuntimeService、AiMigrationAgentRuntime 和终态恢复路径，不新增公开调试回调。

人工一次保存生成以 expectedHead 为父的一个项目提交。运行仓库和项目仓库是两个身份域，绝不要求运行 resultCommit 是项目 expectedHead 的后代。运行仓库保留 source/、baseline/、input 和 marker；项目发布只提取经校验的 source/ 树，去掉 source/ 前缀，在项目仓库生成 expectedHead 的单父提交，不带入 baseline/input/output/.git 或运行 refs。每次有效运行结果至多发布一个项目提交，保存唯一映射 runId+结果版本+operationId → 项目 commit/revision、运行 base/result commit、树摘要和 actor。无源码变化返回 NO_CHANGES，不创建项目空提交或提交事件。

运行首次物化必须来自冻结项目提交，不再直接读取可变 workingCopyPath。重试先核验 run 基线、租约和任务身份，保留已有 source/ 修改及 Git 历史，不能重新复制覆盖中断现场。marker 可能包含部分代码，不能仅凭标签认定无变化。agent-finish 在结果校验之前，不能据此发布。FAILED/CANCELLED 或无有效结果的代码只留运行审计；合法部分成功可发布通过完整性/结果合同校验的源码，但保留逐项 PENDING/失败事实。发布失败须记录 publicationState 和恢复操作，不能丢掉已验证模型结果重跑，或伪装项目提交已成功。

READY 是新迁移创建/取得会话之前的资格；自己的有效会话造成 EDITING 后，执行和重试按所属租约、固定输入和 fencing 复检，不因自己的编辑锁拒绝自己。结果一旦数据库登记，再次投递只协调原操作的 ref/投影/终态，不因自己的 head 推进或第五来源更新而重新跑模型、把已发布事实判为输入过期。其他操作者或其他运行造成的身份变化仍须拒绝。

Git 与数据库不能真正原子提交，因此采用可恢复发布协议：

1. 写入 PREPARING 操作记录及 fencing generation，在候选空间准备对象和内部保护 ref。
2. 校验对象可读、父链、文件树及权限；事务内锁工作区、校验原 head/version/lease，用 CAS 登记提交和 revision、更新数据库 head、写审计及持久事件，一次提交。
3. 数据库提交后更新可重建的展示 ref并广播事件。ref 更新或广播失败不回滚已发布事实；恢复器按操作记录重建 ref，SSE 从持久事件补发。

数据库提交前崩溃的孤立对象不对外可见，不通知“已更新”；迟到旧 Worker 不能发布；对象丢失进入 RECOVERY_REQUIRED。垃圾清理仅处理确定未发布且无任务/报告/基线/会话引用的对象，禁止清理历史基线所需对象。

#### 运行回滚与项目历史

复用现有 history/repo-file/rollback API。未发布运行保留 working-tree、commit（soft）、hard 的运行级语义；回滚仅在非活动运行、持有项目写租约时执行。已发布运行的请求必须带 expectedProjectHeadCommit、expectedWorkspaceVersion 和幂等键，且项目 head 仍等于该运行最后生效的发布映射。hard 回滚从目标运行提交 source/ 树生成向前的 AI_REVERT 项目提交，绝不 reset 项目历史；baseline 不动，产生 pending 和提交 SSE。其他操作已推进 head 时拒绝冲突，不覆盖后续修改。树相同不生成项目提交；回到旧基线内容但新提交 SHA 不同仍须手动确认。

working-tree/soft 只改变运行现场或指针，不把未提交内容冒充项目提交，也不能覆盖项目有效迁移状态；运行视图版本与已发布结果版本分开表达。回滚先准备目标树/制品并记录恢复操作，项目 CAS 成功后修复运行 ref 与制品引用；未完成时进入 RECOVERY_REQUIRED，禁止并发运行/回滚。不假定两个 Git 仓库和数据库天然原子。重放返回同一结果；marker 失败明确诊断，不改迁移终态。

soft 后的 marker 必须是目标 HEAD 树的审计锚点，保留 index/working-tree 差异，不能沿用 git add -A 再提交的实现把差异重新提交而抵消 soft。运行制品按明确 committed ref 派生，不能混用未提交现场。migration-rollback 仅允许回滚端口的 marker/marker/rvport-boundary 专用组合，常规任意 reason 仍拒绝。无改动 agent-finish 可不产生实体提交，由终态 marker 保留审计锚点；不要求项目仓库复制这些空节点。

回滚保持 ai_migration_runs.status，重建版本化 MIGRATION_SOURCE、MIGRATION_DIFF、MIGRATION_PATCH_SERIES 和摘要，旧制品保留。原始扫描证据和历史 manifest 不变；按生效发布映射重算可变迁移状态投影，协调旧 git-history“不得触碰报告域”与 migration-report-loop 回写的冲突。保护报告、发布映射和历史接口引用的运行对象，不能仅因制品入库删仓；回滚掉的历史点用受控引用保护且保持文件可读，不只依赖 reflog GC 窗口。

### 5. 基线确认及持久任务链

确认请求必须包含 expectedHeadCommit、expectedBaselineCommit、expectedWorkspaceVersion、afterConfirm 和 Idempotency-Key；作用域为项目+操作者+操作类型。仅 clean BASELINE_PENDING 可确认 latest；同键同体返回原结果，同键异体 409。READY 时相同目标的全新请求返回 BASELINE_ALREADY_CURRENT，不另建链。

确认事务锁工作区，创建不可变 confirmation，切换 active revision，增加 baselineGeneration，固定 actor、分析参数和模式，写 context/source SSE；选择自动流程时同事务写 chain 与待投递记录。Git 对象已存在，不在确认事务内执行长 Git 命令。

自动链还固定确认时项目报告生成序号、当前报告/草稿版本及 migrationProjectionVersion 作为 reportGuard；KB 完成准备创建报告时及最终发布时都在项目锁下核验。确认后产生的独立报告请求、人工草稿修改或有效迁移投影版本变化使旧链过期，不能等到 KB 完成再取新的草稿当作最初基准。workspaceVersion 用于写操作 CAS，不单独作为永久输入身份：临时会话放弃会增加版本，若 head、baselineGeneration、分析配置身份和 reportGuard 均未变，BLOCKED 链仍可按规则恢复。

链阶段：PENDING_KB → KB_RUNNING → PENDING_REPORT → REPORT_RUNNING → SUCCEEDED；失败为 FAILED，暂时不可执行为 BLOCKED，身份被替代为 SUPERSEDED。每个逻辑步骤有唯一 chainId+step，任务 attempt 可变化；失败手动恢复可创建新 attempt/task，但不得存在两个有效的同一步骤任务。消息/调度恢复都使用数据库唯一约束及已有 outbox/dispatch 修复能力，不能依靠请求线程连续等待。

- NONE：只切换基线，不建 chain。
- KB_STANDARD / KB_AI_ENHANCED：校验可预判的配置（含 AI 模式的个人 REPORT_AI_REVIEW 绑定），配置不足时确认整体返回明确错误，不自动降级。配置成功不表示运行成功，仍在 Worker 验证执行能力。
- KB 语言、架构、范围、排除、规则身份使用显式 scanOptions 或服务端已公开的默认值，写入确认快照。不得从别人的 latest 扫描借用隐藏参数。
- 报告只使用同一确认身份的合法发布来源，必须包含本链成功的 KB run；可纳入届时同一基线下其他合法结果，但一次选定后固定 selection token/manifest，不能运行中跟随 latest。零发现的合法成功扫描可生成空报告；失败/无有效发布则停链，不借用上次扫描。
- 继承确认者个人配置和 actor，不使用 worker/admin/项目创建者替代；自动重试继承原身份。用户手动创建新的扫描/报告使用新触发者配置；管理他人项目不意味着可借用其凭据。
- 报告失败不回滚基线或 KB 结果；基线再变、新 head 发布、人工产生更新报告/草稿导致再生成基线冲突时停止过期链，不能覆盖人工决定。恢复接口沿用原确认者身份，只允许该人恢复；其他用户可按权限发起新的独立任务，不接管他人的个人模型。

### 6. SSE 与前端契约

继续使用现有项目 SSE 路由、事件 ID、afterEventId/Last-Event-ID、重放和项目访问守卫。新增 `source.commit.updated`、`source.baseline.updated`、`source.workspace.updated` 三种 eventType，扩展可选 source 数据字段及 messageEn；taskId 可空，不能伪造 task。事件载荷固定发生时的 workspaceVersion、baselineGeneration、base/head 提交、revision、来源、actor、关联会话/任务及 changedFields。

基线切换同时保留既有 `project.context.changed`，服务旧消费方；两条事件表达不同语义，有各自稳定 eventId，提交/重试不重复生成。其他工作区事件也可发一次轻量 context.changed 指出 sourceWorkspace/readiness 变化，不能谎报 activeSourceRevision 已切换。SSE 是至少一次传输，客户端按 eventId 去重并按 workspaceVersion 忽略旧状态；服务端保证一次业务操作只写一次同类事件，不宣称网络 exactly-once。

源码管理刷新提交列表、三个提交摘要、门禁及确认选项；AI 修复代码框自行刷新已选版本的源码/diff；二者都不通过 SSE 传输代码正文。事件写入与提交/确认事实在同一事务，广播只在提交后发生；跨实例/断线可从数据库恢复。

### 7. 查询接口、推荐和后续验证边界

完整路径、枚举、错误码、分页和联调例子见 [api-contract.md](api-contract.md)。所有路径只返回项目授权范围内已登记的完整 commit，不接受任意 Git revision 表达式、磁盘路径或未登记对象。

源码管理接口不附带 diff；独立源码文件/差异接口供 AI 修复代码框选择明确 base/target SHA，固定分页游标及上限，返回新增、修改、删除、重命名、二进制/过大/不可读等事实，不把空或截断解释为“无变化”。首版 rename 按完全相同 blob 的确定性规则识别，否则按新增/删除返回；不追求不稳定相似度启发式。

overview 增量返回 sourceWorkspace；pending/editing/recovery/uninitialized 优先推荐 assets，保留真实任务状态和旧 reportReview。报告/分析 canStart 与原因码共用门禁，不改阶段数组顺序、不新增 SKIPPED。

本轮不提供候选提交的远程构建/测试能力：既有构建验证、部署、自动化测试继续只针对已确认基线的固定源码和对应成功构建。待确认代码不会被其隐式采用；若旧路径读取可变目录必须改为基线物化。AI 将来对候选 commit 的本地/远程验证是另一个显式能力，不通过这次 change 把未确认代码伪装为正式验证。本轮扫描/报告门禁不自动扩大为禁用所有历史验证操作。

### 8. 报告继承计算与展示查询分离

用户提供的诊断：项目有 828 条复核项，当前报告快照 JSON 约 52.8 MB，原 SQL 40.606 秒；去除大 JSON 提取而保留复核项和人工决定判断后为 1.602 毫秒，前端超时上限 30 秒。这是用户提供的实测，本轮只核对源码，不访问该实例或宣称已复现性能。

当前代码路径为 `ReportReviewGenerationService.readiness → previewRows → ReviewWorkspaceRepository.items → SELECT_ITEMS`；input-preview 同样使用 previewRows，create 在项目锁事务内也调用 items。SELECT_ITEMS 对每条复核项从 `report_review_runs.manifest` 提取 displayEvidence；通用 map 还会在未返回该字段时调用 ReasonDescriptionResolver 补算。因此只去掉 SELECT 字段但复用原映射器仍会产生无关展示计算，不能作为完整修复。

在 ReviewWorkspaceRepository 新增明确命名的继承投影查询（如 inheritanceItems），使用独立不补算展示字段的映射器或类型。查询不连接/读取大 manifest，不在 Java 加载整份报告后再删字段；保留与当前完全等价的 hasManualDecision 逻辑：MANUAL 来源、可靠历史继承标记、人工复核事件、与当前状态匹配的确认清单记录。数据库 EXISTS 与相关索引按真实执行计划验证，不能为变快删除人工判断。

继承投影保留 ReviewSnapshotFactory 需要的 id、identity/evidence hash、origin、决定/恢复状态、双语排除说明及 hasManualDecision；MANUAL 额外保留标题、定位、content/snippet hash、manualDetails、originalSnapshot、createdBy。SCANNER 必须另取 migrationState、migrationRunId 和迁移投影版本/有效发布身份，不能简单删去 originalSnapshot 而丢失迁移状态。优先投影这些标量或独立状态表，不读取完整展示 JSON；人工项不可一概裁剪。

readiness、previewRows、create 继承路径及新增的 AiMigrationReportSource.currentItems/requireUnchanged 调用链全部审计。迁移资格使用轻量可投影计数/摘要；迁移创建和执行冻结使用独立 migrationItems 投影：id、origin、scannerFindingId、sourceFindingIds 映射、标题、定位、风险及迁移输入实际需要的原始证据字段，不连接报告 manifest，不使用会补算 displayEvidence 的通用 mapper。继承投影与迁移投影可不同，不能为复用类型重新扩大查询。原列表、详情、确认和导出保留固定 displayEvidence 及旧数据回退；不移除锁内草稿版本、selectionToken 和并发重检。

| 消费者 | 必要数据 | 明确禁止 |
|---|---|---|
| readiness/input-preview/create → ReviewSnapshotFactory | 继承身份、人工决定/人工内容、迁移标量及有效版本 | report manifest 展示提取、ReasonDescriptionResolver 补算 |
| AiMigrationReportSource → 资格 | 有效报告上下文、可投影计数及稳定摘要 | 为计数读取每项展示证据 |
| AiMigrationReportSource → 冻结/执行 | 报告项与扫描项双轨ID、定位、真实迁移输入证据 | 从 KB latest 重新选输入或按复核状态漏项 |
| 列表/详情/导出 | 既有固定展示证据及回退 | 用轻量对象替代完整响应导致内容缺失 |

验证分为单元语义测试与独立 PostgreSQL 性能回归。单测覆盖全部人工决定来源、AI 自动分流不能冒充人工、同版本继承/跨版本不继承、证据变化/重复匹配、人工补充/恢复、零条目，并断言继承查询不触碰展示快照/补算器。性能夹具同时具备当前有效分析来源与基线，确保 readiness 确实执行继承路径，不通过新门禁提前返回制造快结果。具体规模、耗时与门槛见验证计划；原 SQL 和轻量 SQL 使用相同输入与人工判定，分别记录执行计划、缓冲区及 HTTP 时延。

### 9. Agent 文件按需读取与复核预算

本节改造的是现有报告 AI 复核运行时，不增加 AI 源码修复算法。前端转述的任务三次在 ReportAiBatchPlan 报 INPUT_TOO_LARGE 为外部诊断，本轮未读取其日志/数据。当前源码确实先按 ReviewItemSnapshot、重复的 Source.execution 及每条额外1024字节估算输入，再执行256KiB单批/单项及16MiB累计门禁；模型尚未启动。runBatch 另外对整份源码累计64MiB使用同一错误码，准备源码/结果也存在整块读取。这些限制混合了模型上下文、任务规模和进程资源，必须分别治理。

采用 `report-ai-review.v2` 的文件协议，完整报告及证据事实不变，另建执行投影：

| 文件/索引 | 角色与读取规则 |
|---|---|
| 批次 manifest | 协议版本、plan/batch摘要、固定源码身份、本批输入ID、索引页及读取入口；不嵌入完整报告或所有证据 |
| items 索引页 | inputId、来源、简短标题/定位、sourceAvailable、detailRef、analysisRef、可用evidenceRefs；每页有界，长标题只在导航摘要缩略并标明完整内容引用 |
| 条目证据块 | 完整 originalSnapshot 等原始证据，先按条目/公共 run 分开 JSON 文档，文档字节流按 UTF-8 安全边界分页（包含超长标量）；保留文档引用、根路径、字节偏移、总长与摘要，串联分页内容可无损重组。每 4096 字节建立独立哈希索引，读取只校验涉及的块 |
| 公共分析证据 | 同一run/输入身份的coverage、assumptions、missingEvidence、limitations和执行事实保存一次，多条引用；不同run不得只按文本相同合并身份 |
| 固定源码索引 | 文件身份、行数/大小、hash、可读性与分段入口；沿用不可变源码快照，不使用修复工作区latest |
| output/results.jsonl | 保留每个inputId一条结论及双语依据；证据引用必须属于该条目且可解析到固定来源 |

后端提供 Worker 沙箱内只读读取适配器（随 backend 资源打包，不修改 Agent CLI 或工具源码，不开新网络服务）：接受登记的 ref 与分页游标/源码行区间，返回有界内容、nextCursor、完整长度、hash及是否还有内容；拒绝任意路径、越界引用和跨批/跨任务对象。分页不是证据丢弃，原始内容和缺口始终可追溯；分段访问无需一次反序列化整个大JSON。提示词要求先读本批索引，再按条目读取证据、公共限制及源码，禁止先cat整份证据集或递归输出源码。后端保证读取接口输出有界，但不声称仅靠提示词就能保证第三方Agent永不主动聚合多次读取；上下文耗尽仍是明确执行失败，不能包装为合法证据不足。

#### 预算和分批规则

实施默认值及单位须在后端配置/OpenAPI说明中一致公开，冻结有效配置进plan，不允许请求任意调大：

| 维度 | 首版设计默认值及作用 |
|---|---|
| maxBatchItems | 32；稳定排序后分批，单项大证据可独立成批 |
| maxIndexPageBytes / maxReadBytes | 分别64KiB；约束UTF-8序列化后的单页摘要/单次读取结果，包含响应封装，不是原始证据总大小 |
| maxTotalItems | 保留10000条的任务资源保护；超过需明确条数诊断，不截断候选 |
| maxWorkspaceBytes | 每任务1GiB，统计去重后实际物化的证据、源码、索引及临时文件，预留输出空间；替代旧16MiB证据/64MiB源码混合限制 |
| maxBatchOutputBytes | 保留32MiB每批输出上限，配合单记录/解析深度限制和流式验证，避免readAllBytes |
| 时间/并发 | 每批沿用个人模型maxRuntimeSeconds；任务累计活跃执行上限默认7200秒、串行批次，跨attempt累计，排队时间不计入；配置可降低，不能通过重试重置预算 |

上述为执行资源默认值，不代表模型token上限或效果承诺。所有算术使用long且校验溢出；UTF-8多字节、JSON封装、去重/引用和超长单行需专门测试。超过索引页大小应分页/缩略导航字段并引用原文，超过旧256KiB单条或16MiB原始总证据应分块处理，不直接失败。若引用/结构本身无法合法表示、条数或真实配额超限，明确停止，不静默减项。大源码不再每批全量复制：一次校验物化只读固定输入，批次使用受控引用/只读挂载，禁止可写硬链接污染公共输入；恢复先校验身份与hash，缺失时按原制品重建。

批次计划固定全部应复核ID、顺序、摘要页、证据/公共来源/源码hash、协议及读取适配器版本、预算快照；digest用流式hash或固定对象摘要组合，不重复序列化整个大manifest。默认不在重试中随机重分批；预算变化必须形成不同plan，不能复用旧批次结果。保持人工排除跳过规则、人工决定优先和完整覆盖分母。

检查点仍按 task、planDigest、configurationDigest、batchIndex隔离，并绑定本批输入摘要；只有已完整校验的批次可复用。先查询检查点，再准备本次未完成批的可重建工作区；缓存结果仍验证ID/证据引用，不再次调用模型。部署后v1在途任务仅可根据原固定manifest构造v2新计划并重新复核，不混用v1检查点；旧报告/审计保留，恢复不改变触发者、基线或候选。若固定输入已不可读，明确终止而非取latest代替。

#### 诊断、预检和重试

新增类型化失败，区分 SIZE/COUNT/TIME/OUTPUT/INPUT_INVALID/TRANSIENT_EXECUTION。对外兼容错误概念并提供明确code与diagnostics：phase、limitKind、actual、limit、unit、itemId/sourceRunId（适用时）、batchIndex、totalItems、validatedItems、validatedBatches、planDigest、retryable、recoveryAction和双语说明。安全日志及任务/报告失败元数据保存相同诊断，不输出原始证据、源码、模型密钥或服务器路径。累计读取提前停止时actual标注AT_LEAST，不能虚构完整总大小。

已确定的输入格式错误、对象hash不匹配、条数/实际空间/输出配额超限以及累计执行预算耗尽均不可自动重试；技术性网络/模型临时故障保留现有有上限的重试和检查点恢复。单批模型超时可在剩余累计预算和attempt允许时重试未完成批，并继续扣减任务总预算，不泛化为所有IOException都重试或都不重试。恢复器、消息重投与Worker必须遵守同一判定，不只修改一个日志分支。ReportReviewRuntimeService须保留类型化业务码及诊断到TaskExecutionException，不能包装成HANDLER_FAILED丢失retryable；TaskRetryPolicy以服务端可信分类执行，不能让客户端声明可重试性。

readiness仅基于已有可信统计返回可用的inputBudget摘要；不为预估重新读取/展开52.8MB快照。已知超出真实资源配额时只阻塞AI；未计算时返回UNKNOWN，不宣称已验证。创建/Worker对冻结输入复查，运行中增量计量实际资源；首次已知拒绝不创建任务，Worker才发现则一次明确失败。普通报告及历史可读规则不变，不自动降级，STALE/currentReport/当前修复清单有效性不因本修复放宽。

### 10. 第五类报告来源和迁移状态继承

四类扫描仍是缺陷候选来源；AI_MIGRATION_RESULT 是独立第五类迁移结果来源，保留摘要、逐项结论和制品版本，不将迁移结论再制造为待 AI 复核的新缺陷。selection/contextHash 纳入 runId、结果/制品版本及生效发布映射；不能仅按 kb_scan_runs.sourceRevisionId 关联或只看 run.status=SUCCEEDED。scanRunId 可保留数据库溯源，但不得作为迁移创建的额外 KB 成功硬前置。

区分 inputSourceRevision/projectBaseCommit 与 publishedSourceRevision/projectResultCommit。当前基线等于迁移输入身份时，只有仍匹配该身份的结果可按原规则成为来源；当前基线等于发布结果身份时，迁移记录可作为 RESULT_PROVENANCE 展示来源，必须标明原输入和结果提交，不冒充在新基线上运行的扫描。其他祖先运行只留历史。READY 门禁优先：源码已发布但尚未确认时，第五来源也不能单独绕过门禁生成报告。只有有效迁移结果而无其他来源时，沿用合法来源生成规则，但 candidateCount=0 不能凭摘要生成缺陷。

同源码、相同稳定条目/证据身份才继承 migrationState/migrationRunId；人工决定优先与迁移状态继承分开计算，不能因人工决定不存在丢掉迁移字段。跨新基线不自动继承旧 MIGRATED/MIGRATION_NO_WORK，不通过文件行号相似扣减新扫描风险。有效迁移状态按现有规则影响新报告 formalRiskCount/riskCounts，历史 manifest/导出不重算；所有迁移状态仅描述迁移处置，不替代构建/测试验证。

现 MigrationStatusWriter 直接更新条目 JSON 而不推进草稿版本，必须引入 migrationProjectionVersion（或等价稳定版本）：同事务更新投影和版本，selectionToken、reportGuard、preview/create/publish 均绑定。运行结果/回滚回写按生效版本排序，迟到旧 attempt 不得覆盖新状态。投影失败不倒退迁移终态，但必须持久化待协调记录并幂等恢复，不能仅写日志假定未来会自然修好；未协调结果不得作为当前可信来源。永久错误有可见诊断。

### 11. 现有执行器接入与隔离

迁移 Worker 统一取得项目租约并从固定提交准备运行仓库；容器执行器只访问本次运行所需目录，不得到项目仓库、其他 run、共享凭据目录或 Docker socket。Worker 保留宿主 Docker 控制能力，但按平台生成的目录、标签、镜像身份和任务上下文启动/停止执行器，禁止请求传入任意宿主路径。API/Worker/执行器对同一专用 bind 路径的映射需验证，防止 Docker daemon 把容器内路径误当宿主路径。平台统一维护 CLI，保留技能随执行器镜像交付的规范，不恢复已退役远程技能管理或新增 Compose 服务。

本地验收须构建 backend/executor/Dockerfile 的专用镜像并配置独立 tag；仅默认 Compose build 不覆盖动态执行器。显式覆盖 RVPORT_AI_WORKSPACE_HOST_DIR、执行器网络/资源/标签及清理范围，检查最终有效 mounts。真实执行器配本地模型夹具验证迁移发布/重试/回滚；受控适配器仅覆盖异常注入，不替代容器集成。镜像/CLI/技能身份写入执行记录，旧在途任务无法证明固定源码及运行映射时明确终止或待恢复，不伪造项目 SHA，不覆盖其历史仓库。

## Risks / Trade-offs

- [对象与数据库不一致] → 保护 ref、操作日志、CAS/fencing、故障注入恢复及引用保留；不以一把进程内锁代替分布式一致性。
- [Agent 篡改 Git 或绕过权限] → 候选 worktree 隔离、提交父链/tree 检查、受控配置、服务器决定身份，不暴露仓库路径或裸 Git 命令接口。
- [压缩包原始内容与 Git 导出不同] → 固定 blob 与逐文件 hash 验证、禁用属性过滤、不静默纳入/忽略外部对象；范围和不可读原因显式返回。
- [旧客户端仍传 activate] → 明确 409 与迁移说明，不静默激活；本轮只有后端契约，不能声称旧页面已适配。
- [大仓库和大 diff 成本] → 限制文件大小、响应字节、页数、运行时长和提交范围，异步导入，磁盘配额与取消处理；不在 overview 遍历 Git 历史。
- [Git 分支分叉] → 非快进拒绝，保留当前工作区和基线；用户需在外部完成明确整合，不自动删除修复提交。
- [自动链覆盖人工工作] → 固定操作者/基线与报告生成基线版本，重复/晚到投递校验，不跨用户继承个人凭据。
- [文件按需读取增加Agent操作次数] → 有界索引、公共引用、固定批次和检查点；以大数据量集成验证统计调用次数/时长，不能以漏复核换取速度。
- [分块破坏证据或进程OOM] → 可无损重组、hash/路径校验、流式写入和配额，验证超长标量及中断清理；磁盘配额不等同于Java堆，验收记录两者峰值。

## Migration Plan

1. 新增 schema/约束与受控 Git 能力，保留原 source_revisions 和历史只读物化器；不批量改写旧 SHA、manifest、报告或确认。
2. 新项目首次导入自动初始化。旧项目若无 workspace，返回 UNINITIALIZED/初始化入口，禁止新扫描/报告；用户显式从当前固定 revision 初始化，固定内容在新受管理仓库形成初始 commit 和新 revision/基线，旧 revision 及结果保留历史。该初始化默认 NONE，不自动消费模型或连远端。
3. 原 activate 与导入字段按契约拒绝绕过；部署前由后续发布流程告知客户端变更，本轮不部署。
4. 独立本地数据库演练空库、旧固定 Git/ARCHIVE 来源、初始化失败、重复恢复及历史读取；绝不清空现有 dev/test 数据。
5. 回滚前停止新写入并保留对象/DB备份。已有受管理提交不能降级给旧写入程序直接修改；需要回滚时保持受管理项目只读，不执行破坏性 down migration。
6. 报告AI执行协议升级为v2，检查点以协议/计划摘要隔离；旧在途任务只使用原固定manifest重建计划，无法重建则明确失败。保留历史报告及审计，不混用旧批次、不自动重置配置身份或资源预算；仅在本地夹具演练升级与恢复。

## Open Questions

### 本地故障验收补充的恢复细节

- REPORT_GENERATE 的失联 attempt 先由既有 Worker 清理事务围栏；在队列重试预算内，同一任务转为持久 PENDING，既有投递修复器继续派发。检查点、固定输入、操作者与累计执行预算不重置；投递携带已持久化的次数，旧消息不能降低有效 attempt。其他任务的失联终态规则保持原样。
- 计划和配置摘要采用递归 Map 键排序，避免 JVM 重启改变 `Map.of` 遍历顺序而误隔离同配置检查点。真实配置、协议或读取器内容变化仍隔离旧结果。
- 已取消任务不能通过失效的 attempt 释放租约；独立恢复器检查任务终态，并在项目锁下复核 session/head/version/leaseGeneration 后释放尚未发布的 ACTIVE 会话。PUBLISHING/RECOVERY_REQUIRED 仍由发布日志协调，不能当作普通过期会话丢弃；不等待原 15 分钟租约到期。
- 中断转换为业务取消或失败处理后，清除工作线程中断标志再执行数据库收尾；队列线程复用和 ACK 不继承上一任务的中断状态。该处理不授予旧 attempt 发布权。

当前无待用户选择的内部技术问题。协调决策为沿用 PR #31 全部可投影扫描条目输入、保留运行级历史、经发布映射更新项目代码并接入已有迁移流程。用户关注最终行为，未要求改变已合并输入规则。首次导入不自动分析，后续分叉拒绝，旧项目显式初始化保留历史；远程候选构建和跨服务认证不在范围。实现中若需改变产品行为须更新本 change，不能静默扩大范围。

代码现状、规范边界和任务对应见 [pr31-alignment.md](pr31-alignment.md)。其中列出的现状偏差是实施待处理内容，不是已完成修复。

验收矩阵和 Docker 证据要求见 [verification-plan.md](verification-plan.md)。本文件是设计，不是已运行的验证记录。
