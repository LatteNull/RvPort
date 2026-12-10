## Context

本设计落实 [proposal.md](proposal.md)。当前 application 对 source 编译计划提取 AST，规则接收 source/target profile。API 规则的 `activeTargetGuard`、`portableTargetImplementation` 只有读取点，缺少完整的生产证据构造。现有双端 profile 无法替代两端实际选中的函数、配置和 lowering。

后端 `backend/src/main/resources/analysis/prepare_specialized_analysis.py` 当前产生 schema 1.4、单份 compilation input 和源端共享 BC。KBscanner 工作区的分支选择变更正在独立演进，其静态排除证明具有配置、使用点和完整性边界。产品接入涉及工具与后端两个独立 OpenSpec 根。

## Goals / Non-Goals

目标为同一计算在 x86/RISC-V 上的可追溯数值比较，保留两端位置、实现选择依据、运算语义、输入域和结论强度。支持同源码、条件分支、分文件实现及有界分派集合，保留缺失与歧义分母，复用已经通过验收的候选隔离基础。

本工具负责静态数值比较和显式精度证据消费。KBscanner 负责架构兼容性和迁移缺口。产品任务编排由后端独立 change 接入。本次范围包括工具侧协议、CLI、验证及后端交接文档与合同夹具。任意算法的全域等价证明、自动生成替代实现、自动推断业务容差、执行用户项目以及前端改版列为范围外能力。Docker 内固定数值测试程序用于验收。

## Decisions

### 1. 新请求版本显式选择双端比较

新增请求 schema 2.0，保持 kind `FloatingPointPrecisionScanRequest`，与输出 schema v2 独立演进。新增 `analysis_mode=cross_architecture`。旧请求 1.0–1.4 继续采用 `legacy_migration`，规则默认集合按原版本固定，空规则集合仍为 facts-only。结果扩展显式返回请求版本、analysis mode 和规则版本。新模式传入旧 API 规则返回 `rules_not_available`，给出 KBscanner 职责提示。

新请求由 `request_id`、`analysis_mode`、`endpoints.source/target`、显式 `configuration_pairs`、可选 `pairing_hints`/`accuracy_contracts`、budgets/cache/suppressions 构成。每端包含角色、source revision/content identity、授权 project root、配置 ID、profile、compiler/toolchain identity、build context，以及每配置唯一的编译输入选择器和可选 artifact-set。可用端要求输入完整。不可用端必须显式 `availability=missing` 和 reason，产生证据不足结果。结构非法与明确缺失分别对应 invalid_request 和局部 unknown。

两端允许不同源码修订，必须分别固定并给出配对依据。配置对显式枚举并稳定排序，禁止默认生成全组合。重复、悬空、角色相反、架构/profile 冲突的配置引用拒绝。路径、response files、sysroot 和 artifact 根分别执行现有授权边界校验，项目外系统依赖只能来自固定且授权的工具链根。

### 2. 构造双端实现选择证据

每端按照其真实编译命令和编译器预定义宏解析，记录宏定义、include、编译分支、构建使用点及选择状态 `selected/excluded/unknown`。编译命令须验证目标、ABI、扩展和工具链，不能在源端命令后简单追加 `--target` 当作完整 RV 配置。仅源码 profile 和目标名称不足以证明选中实现。

单次预处理 AST 只提供该配置的活动分支。被排除的 x86 分支在 source 端仍可成为基准，target 端只分析其实际选中计算。相同文件有多个构建使用点时分别处理。运行时分派以谓词约束的候选集合保留，未知特性导致集合未闭合时标记不完整。

KB 分支证据作为可选适配输入，验证 schema、源摘要、配置/使用点和证明完整性，仅复用已证明的选择事实。缺失 KB 报告时工具可根据自身 Clang/构建事实继续；矛盾证据产生局部 unknown。KB 确认 inactive 不能作为两端数值等价证明。

### 3. 计算对采用分层身份和可审计匹配

保留两端独立 candidate descriptor，增加 computation group 和 comparison pair。候选角色、配置、修订、函数/表达式/递推身份与引用分别可追踪。

配对优先级为用户声明并校验端点的对应关系、同源码实体与稳定声明/接口关系、已证明的统一 wrapper/调用/分派关系。名称相似或邻近行号只能生成待核实建议。显式 mapping 声明比较意图，不自动证明算法等价，记录 assumed/verified 的对应依据。多对一关系需证明同一计算边界与参数/输出对应，不能拿多个独立计算拼成一个问题。

同函数配对仍需子候选/数据流关系，不能将其所有运算互相匹配。跨修订的参数次序、类型、长度和副作用契约不兼容时降级。无法匹配的 source 和 target 候选分别保留，目标新增计算也进入分母。配对完成只说明可以比较，不能提升为数值等价。

### 4. 以数值语义描述和差异规则复用现有分析

每端提取 storage/evaluation/accumulation type、运算依赖与顺序、融合/舍入点、归约树、转换、近似操作、fenv、NaN/Inf/有符号零/次正规数行为及 libm 契约。intrinsic 的 resolved identity 映射为受版本约束的语义摘要，按具体操作、重载、参数与目标能力绑定。未知 intrinsic 语义保持局部 unknown，禁止以名称推断数值等价。

| 现有规则 | 新模式职责 |
|---|---|
| long-double-abi | 对应接口的数据表示/精度差异与数值后果，纯布局可移植性只作交接 |
| x87-excess-precision | 对应求值链的中间精度与存储边界 |
| fma-contraction | 对应运算的融合及舍入点变化 |
| unsafe-fp-optimization | 两端有效数值策略差异及受影响计算，保留配置成员审计 |
| floating-environment | 对应计算的状态作用区间及有效环境差异 |
| mixed-precision-conversion | 对应数据流的转换、累加和输出精度变化 |
| fragile-fp-comparison | 数值差异如何影响对应比较和控制流 |
| reduction-reassociation | 同一归约的顺序、精度、补偿和向量 lowering 差异 |
| math-library-variance | 对应调用和输入域的已固定运行库语义差异 |
| architecture-specific-fp-api | 保留旧模式规则，新模式交由 KB 职责契约，intrinsic 事实供数值规则引用 |

新模式增加 `numerical-accuracy-regression`，仅在 accuracy contract 和有效验证证据下判断误差退化。九条既有数值规则 + 此规则构成新模式默认集合。既有单端 NaN 错误或两个相同危险 flag 可作为局部事实，跨端结论必须说明差异依赖；两端同样存在的通用代码缺陷不冒充迁移新增问题。相同 flags 或 AST 也不足以证明运行语义一致。

每个比较候选仍独立评估。规则间可以共享同一计算对的证据，每条结论单独解释其差异机制，重复发布相同机制须去重。配置影响组保持严格语义等价条件，并带完整 comparison member 身份。

### 5. 判定等级与误差准则分别建模

既有 assessment 状态保留 matched/not_matched/unknown/skipped/failed。新增比较结果语义与证据强度独立表达，防止把 confidence 当成证明。

| 结论 | 最少依据 |
|---|---|
| 已证明语义差异 | 完整的双端相关语义事实及可审计差异，例如累加类型不同 |
| 可能数值偏差 | 已证配对及具体差异机制，影响域或实际 lowering 尚不足以量化 |
| 已证明/已观察精度下降 | 同一输入域、可信参考、双方误差、显式判定准则与有效证明或样本 |
| 在已分析范围内未发现差异 | 相关语义维度均有证据且规则未命中，附范围与覆盖状态 |
| 证据不足 | 缺少选择、配对、语义、环境或参考，列明缺口和受影响分母 |

accuracy contract 包含输入域和前置条件、参考方法及版本/精度、absolute/relative/ULP 指标、零附近处理、NaN/Inf/符号零策略、允许阈值及退化条件。无合同不得自动填写业务容差。默认讨论数值一致性风险，不默认 x86 是真值。

精度退化默认要求同一输入/度量下目标误差相对参考严格恶化，且超过合同允许的退化量；“目标超出业务容差”另外记录，两端同样超限不能归为目标退化。符号证明可支持已声明域，数值样本只支持样本集合。双端结果即使不同，目标也可能更准确。

扫描器消费版本化的离线 validation evidence，校验双方源码/配置/二进制摘要、输入摘要、参考/环境、度量和结果原始位型。消费者自行复算可复算指标和门槛，篡改或身份不一致拒绝。来源未受信且无法复核时只作附件并保持 unknown。固定 Docker 测试程序覆盖原生 x86 与固定 RISC-V 执行环境；模拟环境的观察结论明确适用范围。生产扫描不会因收到证据附件而执行任意程序。

### 6. 双端证据、缓存、预算与输出

两端 facts/IR/evidence 各自校验，再构造跨端关系。共享 BC 继续由构建生产者提供，扫描器只读消费。source-preserving 与 build-faithful capability 分别约束声明能力，源端 BC 不能充当 target lowering。每端 AST 分母独立于 BC 成败。

身份包含模式、角色、两端规范化配置/实体、配对依据版本、规则版本及相关语义摘要。绝对目录、扫描时间、并发顺序和无关函数不进入候选身份。缓存只存 canonical 中间产物，可缓存完整可验证的选择/配对中间事实，最终比较、accuracy contract、suppression 和 summary 每次重算。改任一端依赖、工具链或配对版本使相应缓存失效。

统一 coordinator 限制双端前端、配置对、分派路径、匹配边、规则、证据、内存与输出。稳定排序后惰性匹配，避免全项目二次方笛卡尔积。任一端失败、预算或取消仅影响依赖它的计算对，整请求仍共享总 deadline。

结果继续为 v2，通过注册的 `org.rvport.floating-point-scanner.comparison` 扩展保存 endpoint/configuration/selection/computation/pair IDs、双方 refs、pairing basis、结论种类、domain/accuracy contract 和 coverage。summary 分别列计划/完成/未知配置、双端候选、配对/未配对/歧义、逐规则状态。缺失 target 生成 partial/unknown 和可消费缺口，空 Finding 不能宣称安全。

Finding 表达一个比较问题，优先使用可定位 target occurrence，source 位置作为基准并标注角色。普通 affectedCount=1，双端各一个位置仍为一个问题。配置聚合按独立影响成员计数。suppression 增加显式端角色/配置/配对 scope，新模式不沿用旧候选 ID；抑制只改变可见 Findings，覆盖分母与缺口继续保留。所有新增展示文案提供中英文。

### 7. 后端与 KBscanner 交接

工具交付包含 schema 2.0 的完整、缺失目标、部分失败和旧请求合同夹具。后端配套 change 在其独立根实现以下接入，产品上线门禁另行跟踪。

- 将项目配置解析为显式 source/target configuration pairs，分别固定修订、编译输入、工具链和 artifact 身份。
- 处理两个构建产物的 READY/PARTIAL/FAILED/未提供状态。源端就绪不代表目标就绪，明确缺失可提交 partial 请求，运行中的构建由编排层处理。
- 协商工具支持的请求版本与 analysis mode，固定运行快照，重试沿用相同输入身份。过期响应、取消和并发扫描不得覆盖另一轮结果。
- 持久化并透传 comparison 扩展、双语说明和覆盖状态，报告/AI 输入区别风险与证据缺口。当前产品仍发送旧请求期间显示旧模式身份，不能宣称已启用双端比较。
- intrinsic 不兼容、目标实现缺失的交接通过已注册职责 code 和引用处理，不自动启动 KB 扫描或伪造 KB Finding。可选 KB 报告只有在版本、修订、配置、使用点和完整性匹配时才能复用。

后端 Java/Python 改动需在独立 change 中按其整体及受影响模块双覆盖率门槛验收。当前工作区未提交 KB 分支选择实现不视为已发布依赖，不在本工具实施中顺带修改。

### 8. 验收设计

固定双端 Clang/LLVM、交叉 sysroot 与依赖摘要，在 Docker 生成真实两端 AST/BC，测试运行与仅静态分析结果分开记录。单元测试独立覆盖协议、选择、配对、数值规则、误差计算、引用、缓存和错误恢复，集成执行不替代单元覆盖率。

新模式全部规则至少各六个正例、六个反例、三个 unknown，选择/配对额外覆盖跨文件、同名不同接口、多配置、宏、模板、运行时分派、目标缺失与复杂多对一。保留旧模式完整语料及基线，新模式独立 oracle 在 observed 前审定。逐规则 strict precision/recall >=90%、整体 exact >=95%、错误/预算/抑制生命周期 exact=100%。三类关键反例必须通过：安全 x86 宏 intrinsic 不单独告警、目标更准确不判退化、两端同缺陷不判迁移差异。

Python 全部 src、C++ 全部自有可执行源码纳入未加载文件，整体及每个受影响模块行/分支各 >=90%，保留更严格门槛。新增依赖、生成物排除依据随报告公开。

既有单端 S/M/L 及其全部门槛保留。双端扩展固定 20/100/500 计算对及高歧义压力输入，4 CPU/4 GiB，三次冷/热与搬迁重复。初次双端耗时/CPU上限为相应既有绝对限额的两倍，RSS <=4 GiB，热/冷 <=60%；后续相同工作负载相对已审定双端基线回退 <=20%。身份和结果等价、匹配边预算均为硬门禁，新增基线不能由当次结果自动放宽。

工具实现交付从拟交付 Git 原始字节快照构建，执行现有 Makefile 验证入口并接入新的可重复双端 validation/benchmark 目标。从根完成隔离 Compose 全部默认服务构建、一次 up --wait、健康与日志检查，在实际安装包运行双端合同和代表性真实比较。工具包通过与后端产品接入通过分开报告，缺少后端接入时产品双端上线条件保持待完成。

## Risks / Trade-offs

- 实现对应关系存在歧义。用证据化配对和未配对分母限制结论，支持显式 mapping 且保留假设。
- 通用算法等价难以静态证明。比较受支持语义维度，参考域或证明不足时保留可能差异/unknown。
- RISC-V 扩展、libm、运行环境差异。冻结环境身份与能力，模拟验证结果仅适用于该模拟环境。
- 双端分析增加资源。分别复用中间缓存，匹配建立索引并执行预算，保持全局 deadline。
- 协议与默认规则改变。按请求主版本隔离语义，后端能力协商、历史结果和回退均有单独合同测试。

## Migration Plan

先冻结单端基线与双端 oracle，完成 schema/模式分流、双端事实、配对、比较规则和输出，再完成全门禁与安装包验证。工具发布后通过独立后端 change 接入新模式并验收完整产品流程。回退按完整工具和后端版本执行，保留历史新旧报告及其模式，拒绝混用不兼容缓存。

## Open Questions

实施前需固定双端 compiler/sysroot、RISC-V 执行环境和高精度参考依赖的实际版本、许可及镜像摘要，纳入任务清单后方可生成 observed。用户业务容差由可选 accuracy contract 提供，缺失时数值风险分析仍可运行。后端配套 change 的具体名称在其独立提案阶段确定，当前不虚构已存在的 change 或接入完成状态。
