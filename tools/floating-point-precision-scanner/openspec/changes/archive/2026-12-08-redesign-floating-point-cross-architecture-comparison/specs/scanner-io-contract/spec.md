## ADDED Requirements

### Requirement: 双端请求和结果必须独立版本化且兼容历史
请求 schema 2.0 SHALL 要求 analysis_mode=cross_architecture、request_id、独立 endpoints、configuration_pairs，并支持受约束的 pairing_hints、accuracy_contracts、验证证据和既有预算/缓存/抑制选项。旧请求只按旧模式解释。结果 SHALL 保持 v2，在注册的 org.rvport.floating-point-scanner.comparison 扩展中表达角色、配置、选择、配对依据、双端 refs、结论类别、合同和覆盖分母；新增用户可见内容必须双语。字段、引用、摘要与语义冲突在相应层工作启动前拒绝。

#### Scenario: 旧请求和历史报告
- **WHEN** 工具收到 1.0–1.4 请求或展示历史结果
- **THEN** 请求按锁定旧模式处理，历史内容不回填，不自动假设已经获取 target 实现

#### Scenario: 单问题双端位置
- **WHEN** 同一比较问题在 source 与 target 各有一个位置
- **THEN** 发布一条 affectedCount=1 的 Finding，优先使用可定位 target 主位置，source 标为基准，全部引用闭合

#### Scenario: 缺少目标导致零 Finding
- **WHEN** 合法请求只获得 source，尚不能比较
- **THEN** 结果明确 target 缺口、未配对及 unknown 分母，整体 partial，不把零 Finding 展示为已证明无差异

### Requirement: 双端抑制和精度证据必须可追溯
新模式 suppression SHALL 明确端角色、可选配置/配对 scope、路径范围、规则与理由，使用比较候选身份。抑制应用于配置聚合前且不得抹去覆盖缺口。accuracy evidence SHALL 校验生产者、双方输入/构建摘要、参考、域及指标，禁止将未经核验的附件当作证明。

#### Scenario: 仅抑制目标位置
- **WHEN** 合法 suppression 匹配特定 target 配置下的一个比较候选
- **THEN** 仅该候选不可见，其他配置/计算对继续可见，覆盖分母与审计引用保留

#### Scenario: 同路径不同端
- **WHEN** 两端使用相同仓库相对路径和行号
- **THEN** occurrence、证据与抑制引用通过角色和配置身份区分，不能串用

## MODIFIED Requirements

### Requirement: 版本化扫描请求
本要求既有请求字段与 API 单端命中场景适用于 schema 1.0–1.4 的 legacy_migration。schema 2.0 SHALL 遵循双端请求契约并投影为 v2 计算对 Finding，保留以下版本验证、规则选择、suppression、引用、身份、排序与历史兼容要求。

扫描器 SHALL 接受版本化 JSON 请求，必填字段为 `schema_version`、`request_id`、`project_root`、`source_profile`、`target_profile` 和源码输入选择器；源码输入选择器 SHALL 指向编译数据库或显式翻译单元列表。请求 MAY 增加 `bitcode_artifact_set`，其中包含显式 artifact root、manifest 相对路径、预期 manifest SHA-256、required profiles 和 source-mapping 要求。schema 1.3 请求 MAY 为 source/target 分别增加版本化 build context，并 MAY 增加带稳定 finding code、仓库相对路径 pattern、可选行范围和非空理由的 suppressions。请求 MAY 增加 `rules`，以稳定 code 列表选择已注册规则的全部或子集，并可使用显式空列表请求 facts-only；省略 `rules` 时 SHALL 使用该 schema/analysis version 锁定的默认规则集合。未知规则、重复冲突配置、不受支持的规则版本、无理由或越界 suppression、build context/profile 冲突、未知必填语义、不受支持的 schema 主版本、源码输入与 artifact-set 身份冲突 MUST 在分析前被拒绝。

#### Scenario: 有效 AST-only 表达式规则请求
- **WHEN** schema 1.3 请求字段、profiles 和源码路径均有效，未提供共享 BC且选择只依赖可用 AST/profile 证据的规则
- **THEN** 扫描器创建具有同一 `request_id` 的扫描，回显规范化规则、build-context 和 suppression 配置并按依赖生成 assessments

#### Scenario: 有效 AST 加共享 BC 请求
- **WHEN** 源码输入有效且 `bitcode_artifact_set` 的 manifest、摘要、required profiles 和源码身份一致
- **THEN** 扫描器规划 source facts、LLVM facts、evidence 和 enabled rule assessments 四类明确分母

#### Scenario: 显式 facts-only 请求
- **WHEN** 请求设置 `rules.enabled=[]`
- **THEN** 扫描器保留 AST-only 或 AST+IR facts 行为，并在规范化配置中明确未请求风险规则

#### Scenario: 旧请求保持旧默认集合
- **WHEN** 受支持的 schema 1.0-1.2 请求省略规则选择
- **THEN** 扫描器使用该版本锁定的四条核心规则，不静默启用 schema 1.3 新规则

#### Scenario: suppression 缺少理由
- **WHEN** 请求 suppression 使用未知 code、项目根外路径、全规则通配或空理由
- **THEN** 扫描器拒绝请求，返回 `invalid_request` 和可机器识别的 suppression 诊断

#### Scenario: 不支持的主版本或规则
- **WHEN** scan request、其引用 manifest/build context 的 schema 主版本或请求规则版本不受支持
- **THEN** 扫描器拒绝请求，返回 `invalid_request`，并输出可机器识别的版本或 `rules_not_available` 诊断

### Requirement: 全规则独立问题必须分别投影为 Finding
本要求既有请求字段与 API 单端命中场景适用于 schema 1.0–1.4 的 legacy_migration。schema 2.0 SHALL 遵循双端请求契约并投影为 v2 计算对 Finding，保留以下版本验证、规则选择、suppression、引用、身份、排序与历史兼容要求。

每个 matched 独立候选 SHALL 输出一个有自身稳定 ID、assessment、直接事实、conclusion、主位置及闭合 evidenceChain 的 v2 Finding。普通候选的 affectedCount SHALL 为 1；多个证据不得重复计数。不同独立问题 MUST NOT 在输出、存储消费契约或排序阶段再次按规则、文件、TU 或位置合并。同一问题多证据位置可以保留，但每个 occurrence MUST 具有可证明的归属，辅助依赖不能自动变为额外命中。

#### Scenario: API 跨函数结果
- **WHEN** 同一文件两个函数中的独立 API 调用均命中
- **THEN** 返回两条 Finding，各自的主位置、occurrences、证据链和 assessment 仅对应自己的问题，前端按两个 ID 展示即可

#### Scenario: 一问题多证据与位置排序
- **WHEN** 同一语义问题存在多个可信直接证据位置
- **THEN** 仅发布一条结果并保留必要位置，主位置优先，其余按路径、行、列及稳定 tie-breaker 排序，不按随机 hash 跳跃排列

#### Scenario: 历史结果和双语兼容
- **WHEN** 新规则版本生成结果且历史多位置记录仍存在
- **THEN** 新旧结果均遵循 schema v2，历史记录不回填，新增用户可见解释保持中英文字段完整
