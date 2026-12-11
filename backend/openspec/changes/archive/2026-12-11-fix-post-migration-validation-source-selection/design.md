## Context

当前 `BuildValidationService.requireRequestedOrActiveSourceRevision()` 默认使用 active revision，`SourceTaskGate` 对 SOURCE_DEPLOY、BUILD_VALIDATION、AUTOMATED_TEST 统一要求 `confirmedForValidation()`。`SourcePublicationService` 正式发布修复时创建非 active 的固定 revision 并推进 HEAD；只有 `SourceBaselineConfirmationService` 才切换 active。两套规则组合后，迁移后的新候选不能直接验证，而旧基线仍能被默认构建。

`SourceDeployExecutor` 当前按 revision/环境复用部署；`AutomatedTestService` 仅继承 buildRun 的源码和环境字段，工作目录取自请求。`ProjectContextService` 的单一 active revision 又被 build/test/optimization/latest 复用，不能仅修改构建创建入口。

源码以本地 `dev` 的 `c568fc0` 为本次调研基线；此前 bitcode 修复已归档。所有路径相对 backend 根。不存在需要继续实施的其他活动 change。本提案不操作远程，也不把已有用户测试数据作为验收数据。

## Goals / Non-Goals

**Goals:**

- 扫描/报告继续固定已确认分析基线；后续构建验证能够固定尚未确认、但已正式发布的修复源码。
- 创建、执行、重试、读取及 SSE 刷新一致；当前和历史验证不混淆。
- 构建运行有独立产物目录，自动化测试从所关联成功构建继承环境、源码、部署及默认工作目录。
- 明确人工修复、AI 修复、回滚、无变化和恢复的语义，保留全部审计事实。

**Non-Goals:**

- 不自动确认分析基线，不改变 AI 迁移输入条目、报告复核、扫描门禁或 source-only 前置构建语义。
- 不改前端、工具、Agent、Clang/bitcode 编译策略、远程或现有用户环境；不新增基础设施。
- 不新增测试脚本操作系统沙箱，不声称用户可执行的任意脚本无法自行 `cd` 或启动外部程序。本改动保证服务端选取、默认入口与制品关联，不替代任意脚本的行为审计。

## Decisions

### 1. 增加领域验证上下文，不全局替换 ProjectContext

引入后端 `ValidationSourceResolver` 与不可变 `ValidationSourceSnapshot`。analysisContext 继续来自已确认基线；validationContext 供 BOTH/build、test、比较及优化验证链使用。SOURCE_ONLY 继续现有基线/历史规则，不自动消费待确认修复。

公共验证身份包含 projectId、sourceRevisionId、commit、treeHash、origin（BASELINE/AI_REPAIR/MANUAL_REPAIR/AI_REVERT）、publicationOperationId、可空 migrationRunId/resultVersion，以及稳定 sourceIdentity。环境身份另含 runtimeEnvironmentVersion、两侧 environmentId/configVersion。冻结时记录 baseline revision/generation 供审计，但不将单纯基线确认、SSE 序号或 workspaceVersion 递增作为同一修复结果失效条件。

sourceIdentity 基于固定 revision、commit/tree 及实际发布来源生成；基线确认前后继续保留同一发布来源，不能从 REPAIR 改写为 BASELINE 导致假失效。首次导入或无发布来源的已确认基线使用 BASELINE 身份。不同 revision 即使 tree 相同也不自动复用，尤其回滚产生的新提交不能继承原提交的成功验证。

选择次序：

| 当前事实 | 当前验证输入 | 新建当前验证资格 |
|---|---|---|
| READY，无待确认 HEAD | 已确认源码；有修复发布来源则保留该来源身份 | 环境/配置满足即可 |
| BASELINE_PENDING，HEAD 为完整发布的 AI_REPAIR/MANUAL_REPAIR/AI_REVERT | 当前 HEAD 固定 revision | 可验证，无需先确认基线 |
| BASELINE_PENDING，HEAD 来自后续导入 | 不回退基线或更早修复 | 需先确认导入基线 |
| EDITING | 保留上一个已发布验证目标及历史结果用于展示 | 禁止新建当前构建/测试；不编造新版本 |
| RECOVERY_REQUIRED 或发布关联缺失 | 已知固定身份可展示，结果资格待恢复 | 禁止新建/启动当前验证 |
| 未初始化或固定源码损坏 | 无有效目标 | 明确阻塞 |

不能按最新成功 AI task、运行仓库 HEAD、mtime 或未提交目录猜测源码；校验项目提交记录、固定 revision 和发布操作的一致性。AI 来源还校验运行级→项目级发布映射和 source 子树，人工来源校验会话与发布操作。COMPLETED 发布且 workspace 稳定才可用；REGISTERED/RECOVERY_REQUIRED 在恢复完成前不得执行。迁移任务终态与发布完成事实分开：发布完成后日志/摘要收尾失败不撤销代码；关联缺失则返回待恢复，不能借旧基线放行。

替代方案：自动确认 HEAD 会破坏用户的分析基线控制；直接放行任意 revision 会绕过发布边界；仅在前端传新 ID 无法解决 Worker、查询和重试不一致，因此不采用。

### 2. CURRENT 与 HISTORY 明确区分

默认 BOTH 构建 `sourceSelectionMode=CURRENT`。不传 revision 时由后端解析；传入时作为期望值校验，必须等于当前验证目标。旧客户端提交旧基线返回 409，绝不忽略显式选择后换编其他代码，也不继续静默编译旧版本。

`HISTORY` 必须显式传 revision，只接受同项目已确认历史版本或曾完整发布的受管修复版本；不能使用任意未登记候选、运行仓库 commit 或不完整发布。历史模式新任务及其衍生测试/比较始终标记 HISTORY，不参与 CURRENT、推荐、优化完成或归档资格。历史查看无新增限制；旧任务记录和产物不重写。

部署、构建和测试都使用服务端冻结的验证身份，不信任客户端的 publication、actor、commit 或路径。公共源码部署入口保留已确认版本规则；待确认修复的部署只允许由合法 BOTH 构建的内部请求发起，避免扩大一般部署接口权限。

创建事务持有项目锁，选定一次身份并为双端冻结同一 buildBatchId、源码身份和环境快照；任务、脚本、运行登记及已有消息提交机制保持原子性。可选 Idempotency-Key 作用域为操作者/项目/操作，存在时相同请求返回原双端批次，冲突返回 409；不传时每次显式操作是新批次。重放已有幂等键应先完成权限及请求摘要检查，再返回原批次，即使当前 HEAD 已变化也不重新解析并生成另一批次；响应如实标记原批次已陈旧。

Worker 首次执行及恢复均校验固定快照与来源。CURRENT 排队期间被后续提交/回滚取代，启动前明确 SOURCE_VALIDATION_SUPERSEDED，不自动换源码、不重试永久冲突。已经实际执行的运行在输入改变后可完成并保存事实，但只能作为历史展示；不能覆盖新目标状态。历史任务仍校验快照完整性和已绑定环境是否可执行，不接受已删除凭据或失效环境。

### 3. 构建隔离与测试产物绑定

新 BOTH 构建目录由后端生成：`<environmentRoot>/rvport-validations/<sourceRevisionId>/<buildRunId>`。同 revision 的不同构建也必须隔离，防止重建覆盖已成功构建的二进制。SOURCE_ONLY 和已有历史部署路径保持现状。

构建运行保存验证身份、buildBatchId、实际 deploymentId、部署根及安全相对目录、source/target 角色、脚本摘要和环境身份。部署记录增加可空 buildRunId/验证身份；新 BOTH 只能复用同一 buildRun/同一固定身份的成功部署，不能按 revision 找到共享目录就直接复用。远端受控 marker 校验项目/运行/commit/tree/版本；不信任陈旧 marker，打包前校验固定快照内容。重试未成功部署时按同运行清理/重建，仍使用原快照；成功构建不可由任务重投再次执行脚本污染产物。

测试创建校验成功 BOTH 构建、同一当前或显式历史模式、对应环境、同 buildBatch 的双端完整成功。继承 sourceIdentity、sourceRevision、environmentId/version、buildRunId、deploymentId、buildBatchId、默认部署根和测试角色。两个不同构建批次即使源码相同也不能拼成一对。

`workingDirectory` 未提供或为 `.` 时从构建根执行；相对路径如 `build/tests` 在根内解析。为已有客户端保留的绝对路径仅在规范化且远端 realpath 证明位于本构建根内时接受并转成相对目录，其余返回 400。预先拒绝绝对根外、`..`、非法路径；执行前拒绝符号链接逃逸和缺失目录。测试报告回收使用相同根和边界，不退回环境默认目录。API 不返回服务器内部快照路径；授权构建详情已有远端目录字段按现有权限保留。

同一构建上的测试串行占用产物使用租约，租约遵循 task/attempt fencing，成功构建产物目录在使用期禁止部署清理和重写。脚本本身可能修改产物，文档明确此边界；任务重投不可重复执行已完成测试。旧构建缺少隔离目录/验证身份时可读取，但不能在新契约下声称产物绑定可信，要求重新构建。

### 4. 无变更、失败、恢复及回滚

- AI/人工 NO_CHANGES：不创建新验证身份，不让一次“成功任务”清除已有候选；保持上一个正式发布目标。
- 发布前失败/取消：释放租约后恢复原目标；存在先前候选时仍保持先前候选，不一律退回最初基线。
- 发布后收尾失败/取消：以完整发布事实为准；若固定快照、发布操作及必要映射均完整，修复仍可验证。处于恢复态则只读并阻止执行，恢复后同一身份可用。
- 回滚沿用 MigrationRollbackService 的向前发布和 marker 语义。真正改变项目 HEAD 的回滚产生新验证目标；旧构建/测试保留历史。仅运行视图/未提交工作树的回滚不替换项目验证目标。即便回滚 tree 等于基线，若是新的项目提交/revision，仍需新验证。
- 基线确认同一已验证提交：保留构建/测试/比较身份和资格；扫描/报告仍依既有规则刷新。换到其他 revision、环境或后续发布时按实际身份失效。

### 5. 读取、推荐和后续聚合

复用统一解析器，避免在每个服务自建“最新成功修复”判断。build/test/optimization 的领域 context 指向验证源码，并增加 analysisContext、validationContext；项目 overview.currentContext 与 sourceWorkspace 保持分析语义，新增 workflow.validationContext。SOURCE_ONLY latest 不改变。

`CURRENT` 表示属于选定身份，不表示成功。最新活动/失败运行优先，不通过先过滤 SUCCEEDED 回退；build/test 以完整批次选择，不拼接各环境独立最新成功。SOURCE_ONLY 的构建和 bitcode 不充当修复验证成功；候选产生的编译数据库/bitcode 不可被旧基线分析消费。

后续候选的优化轮次在首次接受 BOTH 构建的写事务内按 revision 创建/复用，GET 不写库；已有基线轮次不被改写。OptimizationValidationService、测试比较自动派生及聚合校验完整 sourceIdentity/build/test 引用；全部双端构建和测试成功且精确比较 EQUIVALENT 才显示验证闭环完成。模型配置沿用触发者和既有派生规则。

推荐继续主线既有规则：新 HEAD 待确认时可推荐 assets，但 build 节点必须独立展示可验证修复候选及 canStart，不能显示“需确认基线才可构建”；分析节点仍被基线门禁约束。当前验证已通过但基线未确认时 nextAction 指向确认基线，不借旧基线归档成功冒充候选已归档；不自动创建归档或放宽已有归档前置。阶段顺序仍为 build→test→比较。

发布/恢复/确认/回滚事件沿用项目 SSE，通过现有事件类型的 changedFields 包含 validationContext、build/test latest、readiness 和 overview。事务提交后重新查询必须得到一致目标；事件重投不创建任务，断线重连读取权威快照。只有发布状态改变时改变当前身份，单纯 EDITING 不更换版本。

### 6. 数据和验收

优先采用追加迁移，为新运行保存验证快照、mode、隔离部署归属和必要索引/唯一约束；旧行字段可空并返回 LEGACY_IDENTITY_UNVERIFIED，不批量根据“现在的 HEAD”回填历史。既有已完成历史仍可下载。部署时仅对本次新契约覆盖的旧格式 BOTH/关联测试 QUEUED/RUNNING 执行过渡策略，不强行迁为候选；旧 QUEUED 在执行前以需要重新发起的明确不可重试原因终止，已经运行的旧任务按原固定输入收尾且仅作为历史，禁止假装新契约已验证。SOURCE_ONLY 与独立部署的在途语义保持原状。

单元覆盖解析器状态表、权限/跨项目伪造、CURRENT/HISTORY、双端原子冻结、幂等、目录/marker/产物隔离、Worker 重投和恢复、查询/推荐/SSE、优化与比较；Java 和后端自有 Python 如受影响，整体和受影响模块行/分支均至少 90%。使用现有 coverage gate 核验源码指纹、JaCoCo exec/XML/HTML 和缺失报告门禁，不能仅测试新 resolver。

独立 Compose 中准备包含 A/B 可辨认行为的源码：基线 A 输出 BEFORE，受控发布 B 输出 AFTER；先有 A 成功构建，再在不确认 B 基线的情况下运行 BOTH+测试，实际两端输出必须为 AFTER。使用正常发布服务/协议准备 AI 与人工来源，不只手工写数据库。真实 Agent 或模型无须联网；固定本地执行器夹具输出不同内容并走实际发布和映射。专用本地 SSH 夹具模拟两端，另验证 source-only 仍消费 A、确认 B 后结果不失效、回滚 C 重新验证。不得把夹具当成真实异构机器的性能证明。

## Risks / Trade-offs

- [旧客户端仍发 active revision 或绝对工作目录] → 对相同版本正常兼容，对冲突请求明确拒绝；提供正确 readiness.context、契约和静态 JSON 夹具，不在后端静默改编译对象。
- [隔离目录占用更多磁盘] → 生命周期跟随构建产物及保留策略；测试使用中不得清理，独立验收资源最终清理，不扩大到全局 prune。
- [发布与映射恢复时序] → 当前解析器识别未闭合发布并阻塞；完整发布身份不取决于 AI task 的外层终态。
- [脚本绝对路径或自行 cd] → 固定默认目录与产物关联不能证明任意脚本内容，文档提示脚本应相对构建根，验收必须观察实际输出/源码标记。
- [运行中产生新版本] → 运行输入冻结、隔离执行和历史归属保留；CURRENT 查询重新求值，不追改任务输入。

## Migration Plan

1. 完成追加 schema、旧记录/在途策略及默认单元后，在独立数据库演练迁移与启动。
2. 接入统一解析器、冻结/部署/测试，再切换领域读取和 SSE；同步后端契约及夹具。
3. 运行默认独立单元、覆盖率门禁、完整 Compose 和版本可观察验收；保留命令、tree、镜像、报告和资源清理证据。
4. 回退程序须先停止接收新格式验证任务并等待/安全终止新任务，使用支持新 schema 的前一兼容版本；禁止让旧 Worker 消费新身份任务。保留新增列与历史制品，不删除业务数据实现回退。本次不执行真实部署。

## Open Questions

无阻塞业务决策。数据库列名、内部类拆分可在实施时按现有模式确定；公共字段、选择规则和错误边界以 contracts.md 及规格为准。发现超出范围的任意脚本沙箱、跨架构执行能力或历史数据修复需求时单独报告，不扩大本 change。
