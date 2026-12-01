## Context

本文路径除特别说明外均相对 `backend/`，实施保持 `dev`。外部反馈只确认 DSH、AVX example、约 800 多条结果、进度约 35% 和通用错误码；没有故障任务、部署镜像、实际模型配置或原始退出证据。当前仓库锁定 DSH `0.1.0-rc.8`，不能据此认定外部部署也使用该版本。

当前链路为 `ReportReviewRuntimeService → ReportAiReviewRuntime.runBatch → DeepSeekHarnessAgentRuntimeAdapter/ConfigurableAgentRuntimeAdapter → DefaultCodexProcessRunner → agent_process_supervisor.py → report_review_sandbox.py → dsh → 模型接口`。DSH 不经过 OpenCodex；共享执行器也服务 CODEX、OPENCODE、兼容性 probe 和测试比较，须回归这些消费者。

已由源码确认的诊断缺口：

1. `runBatch` 收到 `CodexProcessResult` 后，一般非零退出只抛出通用 `IOException`，丢失退出码、stdout/stderr 与耗时。只有沙箱固定标记有特殊处理。
2. `run` 仅给 `ReportAiFailure` 补充批次上下文；`ReportReviewRuntimeService` 也仅持久化该类型的 diagnostics。普通执行失败缺少定位信息；其局部随机 `attempt` 是发布标识，不能充当 Worker attempt。
3. `OutputCollector` 只保留 stdout/stderr 合计前 64 KiB，后出现的 stderr 可能完全消失；stdin 失败可把观察到的进程退出覆盖为合成值 -1。
4. `ReportAiResourceGuard` 的未知 checked exception 分支丢失原因。日志服务先写文件、再生成脱敏 excerpt，不能直接把原始 Agent 输出交给日志服务。
5. 进度为 `10 + 50 * 已验证条目 / 全部条目`，不是实时模型进度。35% 可能是上个完成批次或重试前留下的数值，不能推断故障批次或根因。

现有检查点已按 task/plan/configuration/batch 固定，存在第二批失败后恢复的模拟单测。本线程 explore 在独立 Docker 重跑 31 项现有测试通过；这不是本 change 的新实现验证，也不是外部 DSH 故障的真实复现。

## Goals / Non-Goals

**Goals:**

- 每次失败可关联到真实任务尝试及批次，安全地区分已观察到的启动、模型请求、沙箱、进程 I/O、超时、清理和未知故障。
- 采集成本有界、UTF-8 不损坏、错误尾部可用，任何公开或持久化诊断先经过白名单及脱敏。
- 确定性失败终止，临时与未知故障遵循有界策略；固定输入、原触发者、已验证检查点和累计预算不变。
- 固定真实 DSH 与 AVX 同类大输入在独立本地环境完成成功、失败、恢复闭环，清楚区分外部根因与本地受控故障。

**Non-Goals:**

- 不修改前端、`tools/`、根/前端/工具独立 OpenSpec 根，不访问远程环境执行修改或实验。
- 不引入新 Compose 基础设施、第三方代理、全局日志平台或新诊断 API；本地模型服务仅为验收夹具，不进入产品默认服务。
- 不默认升级 DSH、增加第三方源码补丁、放宽沙箱、扩大模型预算或缩减复核条目；不修改 AI 结论、人工优先和确认清单语义。
- 不把原始第三方文本当作可信诊断，不保证从已丢失的历史输出恢复根因。

## Decisions

### 1. 分离底层执行事实、失败分类和报告上下文

在 `codexprovider/agentruntime` 建立可复用的执行事实及安全摘要组件，抽取 `ProbeDiagnostics` 中适用的信号识别逻辑；报告层补充领域身份，不让共享进程执行器依赖报告类型。保留现有结果构造方式以兼容调用方。

执行事实保留观察到的受管进程退出码（本实现直接等待的是 supervisor）、timeout、启动/I/O 失败种类、清理状态、执行与清理耗时、流计数。没有启动进程时 `exitCode=null`，不能用 -1 冒充真实退出；已有合成返回值保留为兼容字段，新增 `processExitCode`/`exitCodeOrigin` 区分。信号终止仅在有证据时记录，不凭 137 宣称 OOM。stdin 失败不覆盖独立观察到的退出事实。

报告执行失败采用明确的受控类型承载安全事实和重试分类，不滥用目前面向输入/资源错误、固定 `retryable=false` 的 `ReportAiFailure.invalid`。保留 `REPORT_AI_EXECUTION_FAILED` 兜底和 `REPORT_AI_TIMEOUT`、`REPORT_AI_SANDBOX_UNAVAILABLE` 等既有专用码。未知 checked exception、启动抛错、非零退出和超时均走同一诊断收口；中断、取消和 `TaskAttemptLostException` 继续走原控制流。

备选：只在 `runBatch` 拼接 stderr，不能解决输出已被截断、底层启动异常和落盘泄漏，因此不采用。

### 2. 分流有界保留并标明丢失部分

默认 stdout、stderr 各最多保留 64 KiB UTF-8 文本，各自采用 16 KiB 头部加 48 KiB 尾部；小输出完整保留，重叠不重复。保留片段附读取器分配的全局序号，`mergedOutput` 从保留片段按观察顺序生成，最多 128 KiB。不承诺两个 OS pipe 的物理写入顺序，不再声称被截断的结果是完整原始输出。

同时限制保留片段数量（上限 4096，合并相邻片段或淘汰最旧中段），总保留文本及合并副本不超过 256 KiB，计数器使用有界安全 long。管道仍持续排空；达到保留限额不意味着停止读取或阻塞 CLI。记录每流 observed/retained/dropped bytes、truncated、captureComplete；EOF/清理期限导致采集不完整时明确表达。

分块解码保留 Unicode 边界；截断、清洗和 JSON 编码后仍须有效 UTF-8。保护令牌跨块、跨头尾裁切的边界：原始有界文本只在内存中供内部解析，不直接进入公共摘要。已裁切、不可确认安全的自由文本片段不作为可展示摘要。公共摘要由白名单分类模板生成，最终再限长；现有需要结构化输出制品的调用方必须使用既有/补强的持久化前脱敏入口。

备选：仅增大共享限额仍会被 stdout 占满；只保留尾部又丢失启动线索，均不足以满足定位要求。

### 3. 有来源的安全分类，而非匹配任意日志文本

优先使用 supervisor/adapter 自身的结构化事实，其次使用固定 CLI 版本中已验证的错误事件结构和状态字段；普通工具输出、源码和 prompt 中出现的字符串不能改变重试分类。记录 `signalSource`，无法辨识时使用 `UNKNOWN`。复用 probe 规则时须补回显伪造与优先级测试，不能把现有 substring 匹配直接升级为所有业务的可信决策依据。

| component / category | 可信证据示例 | 报告策略 |
|---|---|---|
| AGENT_START / CONFIGURATION | supervisor 启动失败、缺失组件、固定 DSH 初始化错误事件 | 不自动重试；检查 CLI/配置 |
| SANDBOX | 受管沙箱拒绝且标记来源明确 | 不自动重试，保留专用码 |
| MODEL_REQUEST / AUTHENTICATION | 固定 CLI 错误事件中的 401/403 | 不自动重试；检查个人配置 |
| MODEL_REQUEST / INVALID_REQUEST | 已验证的模型不存在、协议或上下文不兼容错误 | 不自动重试；未知 4xx 不猜测 |
| MODEL_REQUEST / RATE_LIMIT、SERVICE_UNAVAILABLE、NETWORK | 已验证的 429、5xx、连接中断信号 | 满足剩余 attempt/预算才允许重试 |
| EXECUTION / TIMEOUT | 后端真实截止时间触发 | 保留超时码，满足剩余预算才重试 |
| PROCESS_IO | 明确的 stdin 或采集故障 | 有界重试；不伪造上游模型错误 |
| CLEANUP | 已确认进程树未清理完成 | 先按现有监管结束，不启动重叠重试；无法收敛进入明确终态 |
| UNKNOWN | 非零退出但无可信分类证据 | 保留通用码和有限重试，不宣称根因 |

`PROXY` 路由分类只供实际经过代理的 CODEX CHAT 回归使用，DSH 记录 `NATIVE_ADAPTER`。CLI 版本取受管镜像的已校验版本/锁摘要；非受管可执行文件不能按名字硬编码版本。缺失版本记录 UNKNOWN，生产执行不临时下载依赖。

密钥、Bearer、URL userinfo/query、代理 token、完整 prompt、源码、上游响应正文、内部路径和堆栈不得进入新的诊断对象。中文 `message` 与英文 `messageEn`、恢复动作使用稳定模板；错误摘要最多 2048 UTF-8 bytes，单个诊断事件序列化后最多 16 KiB。不能安全生成摘要时仍持久化结构化事实及 UNKNOWN 双语说明。

### 4. 批次诊断持久化与对接

诊断采用 `report-ai-execution-diagnostic.v1`，字段和示例见 [接口契约](interface-contract.md)。`attemptId` 必须来自 `context.attemptId()`；现有发布 nonce 使用独立名称，不冒充执行尝试。`batchIndex` 从 0 开始，`batchNumber` 从 1 开始；计划前失败没有批次时为 null，不虚构第 1 批。

每批进入执行时写安全开始记录，失败时写唯一关联的失败记录；成功检查点复用也记录恢复事实。失败诊断先构造安全值，再通过当前 attempt 的 `context.publish/log` 写入报告 failure summary 和复核运行 summary，同时供既有日志增量及下载接口读取。领域写入和日志投递遵守现有事务/围栏规则，广播失败不能回滚已持久事实或改变重试决策，重复投递不得重复执行已终结任务。

报告 summary 展示当前/最后一次失败；任务追加日志按真实 attempt 保留以往失败，即使后来成功，旧失败事实仍可追溯，不把先前失败变成当前成功报告的错误。沿用既有项目访问守卫；API 不增加任意文件读取入口。旧数据缺少 diagnostics 合法，不能回填假退出码。

原始故障不能被 finally 中的预算结算或清理错误静默替换。将可安全描述的次要失败单独记为有界 secondary 分类；失去 attempt 后禁止领域写入，只允许关联旧身份的脱敏运维日志，围栏控制流优先。

### 5. 重试接入现有 Worker，而非 Adapter 内无限循环

报告执行异常携带服务端产生的重试分类，`TaskWorkerService/TaskRetryPolicy` 结合类型、既有 maxAttempts、剩余报告累计预算、取消和围栏状态决定是否重试；其他任务类型的规则不因本 change 改变。保持现有队列重投/退避策略，不增加独立立即重试循环。`retryable` 仅表示分类允许，实际 `retryScheduled` 与不调度原因由 Worker 的最终决策日志表达。

固定输入、原 actor、plan/configuration digest 不变时，同一任务只补执行未完成批次；已验证检查点须重新校验合法性。失败批次即使有可解析结果也不保存为成功检查点，不发布残缺报告或以 INSUFFICIENT_EVIDENCE 填充缺项。不同任务的人工重新生成仍独立执行，不串用旧任务检查点。

已预占的执行预算继续按原规则结算，Worker 失联预占不归零。采集/诊断格式升级不应无理由改变 AI 文件协议或结果语义；确需改动执行输入/资源身份时更新相应 digest 并明确隔离旧计划，不混拼。

### 6. DSH 复现与修复的证据等级

本地先建立固定版本真实 DSH 的标准成功路径，再在本地模型夹具注入受控错误；不能仅 mock Adapter，也不能让夹具直接写最终报告绕过 DSH 工具调用。真实 DSH 要读取固定证据/源码，写出全部结果，由后端校验并发布。

AVX 同类验收优先使用可追溯示例扫描输出和对应固定源码，记录来源、许可、源码/扫描 manifest 摘要和真实候选数量。若原示例不足 800 项，可在后端验收目录构造有明确标识的 AVX 源码扩展并运行未修改的扫描工具，区分原始与扩展输入；禁止仅复制问题 ID 凑数量。至少覆盖 800 个有效候选、25 个批次；以实际批次计划为准，不强制伪造 35% 故障点。

中间批次的错误在多次前序成功后触发。鉴于 CLI 可能自行重试，夹具须记录请求与故障窗口，保证一轮 Agent 确实以非零退出交给 Worker，随后自动恢复只重跑失败批次。另执行永久认证失败、持续临时故障耗尽预算、输出先超限后失败、取消与重复投递。

DSH patch 中当前声明 `contextWindow=131072`、`maxTokens=8192`，它们只是配置声明，不是模型真实能力证据。记录并核对实际执行路径；仅在本地证据证明参数/HMR/工具协议等后端集成问题时修复，不预设这些值或 Node 版本是根因。第三方内部缺陷不能通过擅自升级或打补丁绕过本轮范围。

交付分清：已确认诊断缺陷、真实 DSH 受控故障复现、外部原始故障是否复现。即使外部问题不能重现，仍必须完成本地成功及故障恢复验收，列出缺少的部署/模型/请求/退出证据；不能把“无法复现”用于跳过质量门禁。

### 7. 质量与回归范围

所有编译、安装、单测和验收在独立本地 Docker；按模块顺序并限制 CPU、内存、并发。先用默认无数据库开关的 `unit-test` 镜像执行 `clean verify`，整体及每个受影响包行/分支至少 90%；数据库条件测试另作补充，不能补足独立单测缺口。实际 JaCoCo exec/XML、当前源码指纹、未加载类和缺报告门禁都需核验。

受影响模块至少评估 report.review、codexprovider、agentruntime、worker、实际改动的 task 与后端自有 Python；新增诊断/模型夹具脚本有正常、边界和异常单测，排除第三方/生成代码须写明理由。共享输出变化回归三个 Adapter、probe 和测试比较。最后从仓库根对全部默认 Compose 服务构建并一次 up --wait，检查健康、日志、标准报告和 AI 报告；模型夹具使用专用本地网络，不新增产品服务。

## Risks / Trade-offs

### 实施证据补充：DSH 运行依赖链接

本地固定 rc.8 启动在 `.runtime/.dsh/profiles/node_modules` 建立 431 个依赖链接，包括嵌套版本及未安装的可选依赖。现有资源守护把它们一律判为 `REPORT_AI_INPUT_MODIFIED`；后续批次的沙箱目录保护也会拒绝缓存链接。修复仅允许该缓存子树内指向镜像 `/opt/rvport/agent-cli/node_modules` 中同名包的链接，解析已有父目录防止链接逃逸；不遍历、修改或重复计量只读依赖目标，仍计量链接本身。不允许 input/source/output 链接，不改变 Landlock/DAC 权限，不修改第三方包。该本地缺陷不能等同于外部未知的 `REPORT_AI_EXECUTION_FAILED` 根因。

固定 DSH 的语义终态若被截断或含多个终态前缀，保持 UNKNOWN，避免把上游正文伪造的末行当可信分类。取消/失去 attempt 的决定仅进入带旧身份的安全运维日志，不写已失效的任务领域数据。

- [外部部署和模型未知] → 明确证据等级，不将本地受控错误当原始根因；保留安全证据收集清单。
- [DSH 日志格式或版本不同] → 固定版本验证错误结构，来源不可信即 UNKNOWN；不以任意 substring 控制重试。
- [保留尾部改变旧输出断言] → 更新有界输出契约并回归全部消费者，小输出内容保持一致。
- [截断切断凭据或暴露源码] → 自由文本默认不进入公共诊断，白名单事实生成模板，所有持久化出口验证哨兵无泄漏。
- [重试与 attempt 竞争] → 使用真实围栏身份，状态写入条件更新；重试日志与检查点不冒充报告成功。
- [诊断写入失败遮盖原故障] → 保留主要分类和有界次要诊断，Worker 日志兜底；不得绕过围栏或重复调用 Agent。
- [长批次验收时间与 CLI 自身重试] → 本地夹具设置有界故障窗口、记录实际调用和退出，复用固定源码但不复用旧验收结果。

### 实施证据补充：取消后的报告收尾

真实 DSH 调用期间取消任务，原报告线程在带中断标志时结算预算、写失败摘要，触发 JDBC 连接已关闭，导致任务已 CANCELLED、报告仍 RUNNING，直到定时终态收敛。修复后取消/中断/失去 attempt 路径保留预占预算且不再执行旧 attempt 数据库写入；Worker 清理中断后复用独立终态服务，重新锁定当前 CANCELLED 任务并收敛报告，再结束旧执行句柄。此操作不使用旧 attempt 发布能力，不能修改成功报告或新 attempt 的结果。数据库暂不可用时仍有原定时收敛兜底。新增默认单测、独立事务测试与真实 DSH 取消验收。

## Migration Plan

仅新增兼容字段与诊断格式，优先复用现有 JSON summary、任务日志、运行记录，不要求数据初始化或历史回填。发布时 API/Worker 使用同一镜像；旧客户端可继续读取现有错误码、状态和日志。回滚恢复旧镜像，新增字段允许被忽略，保留已有诊断历史；不能删除检查点、报告或用户配置来恢复服务。

## Open Questions

- 外部实际 DSH/镜像版本、个人模型型号与提供方、失败任务/批次原始事实未知；不阻塞已确认诊断缺陷的实施。
- 本地真实 DSH 的可识别错误事件以实验确定；未取得可信信号的故障保持 UNKNOWN，不凭猜测添加永久失败规则。
- AVX 原示例完整版本是否可获得尚未确定；验收记录必须标注同类输入差异，不能把后端扩展夹具称为原始数据。
