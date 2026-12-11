## MODIFIED Requirements

### Requirement: 构建验证必须基于成功源码部署创建
后端 SHALL 提供构建验证创建 API，并 SHALL 创建构建任务和构建运行。`BUILD_VALIDATION` worker SHALL 在执行构建脚本前基于项目当前运行环境配置自动创建或复用同固定源码、同环境配置版本及对应构建运行身份下的源码部署记录。构建验证不再要求前端预先调用源码部署创建接口。

BOTH 的可选源码版本 SHALL 按 CURRENT/HISTORY 验证选择协议处理，默认选取完整发布的修复 HEAD；仅没有待确认候选且工作区 READY 时使用已确认源码。待确认导入、未闭合发布和编辑阻塞时不能静默回退。双端 SHALL 冻结相同 sourceIdentity、mode、buildBatchId 和环境身份；SOURCE_ONLY 保留原已确认源码语义。

#### Scenario: 创建双环境构建验证
- **WHEN** 已登录用户调用 `POST /api/projects/{projectId}/builds` 并提交构建脚本、可选源码版本和超时时间
- **THEN** 后端 SHALL 校验当前用户有权访问该项目
- **AND** 后端 SHALL 读取项目当前运行环境配置
- **AND** 后端 SHALL 校验源环境和目标环境都已配置且已启用
- **AND** 后端 SHALL 为 source/x86 和 target/RISC-V 环境分别创建独立的 `BUILD_VALIDATION` 任务和 `build_runs` 记录
- **AND** 每个 `BUILD_VALIDATION` worker SHALL 在执行构建脚本前查找同固定源码、同环境配置版本及对应构建运行身份下的可复用源码部署记录
- **AND** 对缺少成功部署的环境，worker SHALL 在当前构建任务内执行源码部署
- **AND** 对已经存在成功部署的环境，worker SHALL 仅在部署归属同一构建运行且验证身份/marker 匹配时复用对应 `source_deploy_runs` 记录
- **AND** 两条构建运行 SHALL 保存同一个环境配置版本
- **AND** 响应 SHALL 返回构建运行 ID、任务 ID、环境 ID、源码版本 ID、环境配置版本和初始状态

#### Scenario: 缺少成功部署时自动准备
- **WHEN** 当前运行环境下缺少源环境或目标环境的成功源码部署记录
- **THEN** 后端 SHALL 仍然创建对应环境的构建任务和构建运行
- **AND** `BUILD_VALIDATION` worker SHALL 在当前构建任务内自动执行源码部署
- **AND** 后端 MUST NOT 返回 `SOURCE_DEPLOYMENT_NOT_READY` 要求前端先手动部署
- **AND** 对应环境构建脚本 SHALL 在源码部署成功后开始执行

#### Scenario: 拒绝跨版本部署
- **WHEN** 存在成功源码部署记录但其环境配置版本不是当前项目运行环境配置版本
- **THEN** 后端 SHALL 将该部署记录视为非当前可用输入
- **AND** `BUILD_VALIDATION` worker SHALL 为当前环境配置版本自动创建或复用新的源码部署记录

#### Scenario: 任一环境部署或构建失败不阻止另一环境
- **WHEN** 双环境构建任务已经创建
- **THEN** 任一环境部署或构建失败 MUST NOT 阻止另一环境任务执行或写回结果
- **AND** 两侧部署和构建结果 SHALL 独立保存退出码、状态和日志引用

#### Scenario: 拒绝客户端指定源码部署记录
- **WHEN** 用户创建构建验证并提交 `sourceDeploymentIds`
- **THEN** 后端 SHALL 返回 `BUILD_SOURCE_DEPLOYMENTS_DEPRECATED`
- **AND** 后端 MUST NOT 使用客户端提交的源码部署记录作为构建输入

### Requirement: 构建验证列表必须默认收敛到当前上下文
构建验证列表 API SHALL 默认返回当前范围对应源码 和当前运行环境配置版本下的构建记录，并 SHALL 支持显式查看历史记录。

当前过滤 SHALL 区分 scope 和 CURRENT/HISTORY；未指定 scope 时分别按分析基线筛选 SOURCE_ONLY、按 validationContext 筛选 BOTH 后统一排序分页和统计 total。响应 SHALL 提供 validationContext、mode 和明确的新鲜度，历史模式即使源码相同也不能充当当前验证。

#### Scenario: 默认查询当前构建记录
- **WHEN** 用户调用 `GET /api/projects/{projectId}/builds` 且未指定 `sourceRevisionId`、`environmentConfigVersion` 或 `includeStale`
- **THEN** 后端 SHALL 使用范围对应源码（SOURCE_ONLY 为分析基线，BOTH 为当前验证目标） 作为默认源码版本
- **AND** 后端 SHALL 使用当前项目运行环境配置版本作为默认环境版本
- **AND** 响应 MUST NOT 混入旧源码版本或旧运行环境配置版本的构建记录

#### Scenario: 显式查看历史构建记录
- **WHEN** 用户调用构建列表 API 并显式提交历史 `sourceRevisionId`、历史 `environmentConfigVersion` 或 `includeStale=true`
- **THEN** 后端 SHALL 按请求参数返回匹配历史记录
- **AND** 响应 SHALL 标明每条记录是否属于当前源码版本和当前运行环境配置版本

#### Scenario: 构建记录返回陈旧原因
- **WHEN** 构建记录不属于当前范围对应源码 或当前运行环境配置版本
- **THEN** 响应 SHALL 返回 `currentSourceRevision=false` 或 `currentRuntimeEnvironment=false`
- **AND** 响应 SHALL 返回 `staleReasons`，取值至少支持 `SOURCE_REVISION_CHANGED` 和 `RUNTIME_ENVIRONMENT_CHANGED`

### Requirement: 构建运行必须提供 latest
构建运行领域 SHALL 提供当前 Context 下的 latest 接口，支持区分 x86 构建和双环境构建验证。latest 返回当前记录时 SHALL 提供可回填构建脚本和脚本摘要。

mode=VALIDATION 的 context.sourceRevisionId SHALL 指向验证目标，并同时返回 analysisContext、validationContext；mode=SOURCE_ONLY SHALL 保持分析基线上下文。缺少可信验证身份的旧记录只作为历史且标明原因；两侧不同批次不得拼接，最新失败不得被旧成功覆盖。

#### Scenario: 查询 x86 构建 latest
- **WHEN** 已登录用户调用 `GET /api/projects/{projectId}/builds/latest?mode=SOURCE_ONLY`
- **THEN** 后端 SHALL 返回统一 latest 外壳
- **AND** `execution` SHALL 指向当前源码版本和当前运行环境版本下最新 source-only 构建运行
- **AND** `result` SHALL 包含构建环境、部署记录、构建状态、日志入口和 artifact 摘要
- **AND** 当 `freshness=CURRENT` 且 `result` 存在时，`result.command` SHALL 返回完整构建脚本用于前端回填
- **AND** 当 `result` 存在时，`result.commandSummary` SHALL 返回脱敏脚本摘要

#### Scenario: 查询构建验证 latest
- **WHEN** 已登录用户调用 `GET /api/projects/{projectId}/builds/latest?mode=VALIDATION`
- **THEN** 后端 SHALL 返回统一 latest 外壳
- **AND** `execution` SHALL 指向当前 validationContext 和环境身份下最新完整构建批次或运行摘要
- **AND** `result` SHALL 包含 x86 与 RISC-V 构建运行摘要
- **AND** 当 `freshness=CURRENT` 且 `result` 存在时，`result.command` SHALL 返回完整构建脚本用于前端回填
- **AND** 当 `result` 存在时，`result.commandSummary` SHALL 返回脱敏脚本摘要

#### Scenario: latest 脚本 payload 缺失或校验失败
- **WHEN** 用户查询构建 latest
- **AND** latest 选中的构建运行脚本 payload 不存在、无法解密或 SHA-256 校验失败
- **THEN** 后端 SHALL 返回安全错误
- **AND** 后端 MUST NOT 使用 `build_runs.command` 摘要冒充完整构建脚本

#### Scenario: 构建 latest 不跳过失败
- **WHEN** 当前 Context 下最新构建运行失败
- **THEN** latest SHALL 返回失败 execution
- **AND** 后端 MUST NOT 回退到更早成功构建

### Requirement: 构建 readiness 必须返回源码和环境事实
项目级 readiness 在 `stageId=x86-build` 或 `stageId=build` 时 SHALL 返回构建所需前置条件。

stageId=build 的 ACTIVE_SOURCE.referenceId 和 context.sourceRevisionId SHALL 指向 validationContext，额外提供 analysisContext；完整发布的修复候选无需确认即可验证。stageId=x86-build SHALL 保持已确认分析基线语义。EDITING、未闭合发布、待确认导入与期望身份冲突 SHALL 返回真实双语阻塞原因，不能将可验证修复与导入候选混同。

#### Scenario: 查询 x86 构建 readiness
- **WHEN** 用户调用 `GET /api/projects/{projectId}/readiness?stageId=x86-build`
- **THEN** 后端 SHALL 返回 `ACTIVE_SOURCE` 和 `SOURCE_ENVIRONMENT`
- **AND** 如果已有当前 Context 的源码部署执行记录，后端 SHALL 返回 `SOURCE_DEPLOYMENT`

#### Scenario: 查询双环境构建 readiness
- **WHEN** 用户调用 `GET /api/projects/{projectId}/readiness?stageId=build`
- **THEN** 后端 SHALL 返回 `ACTIVE_SOURCE`、`SOURCE_ENVIRONMENT` 和 `TARGET_ENVIRONMENT`
- **AND** 缺少任一运行环境时对应 prerequisite SHALL 返回 `MISSING`

#### Scenario: 环境配置过期
- **WHEN** 构建相关记录的 `environmentConfigVersion` 不等于项目当前运行环境版本
- **THEN** 对应 prerequisite SHALL 返回 `STALE`
- **AND** `reasonCode` SHALL 为 `RUNTIME_ENVIRONMENT_CHANGED`

#### Scenario: 直接发起后续构建验证
- **WHEN** 源码、所需源/目标环境和有效脚本已具备，但没有前置 x86 成功记录或报告
- **THEN** SHALL 允许 BOTH 验证创建并在任务内准备源码，不要求前置构建、报告或人工确认；配置就绪不承诺实际连接/构建成功，运行失败如实保存。

## ADDED Requirements

### Requirement: 后续构建必须按统一验证目标冻结双端批次
BOTH 构建 SHALL 默认使用 CURRENT 验证目标，保存固定源码、发布、环境及 buildBatchId；SOURCE_ONLY SHALL 保持分析基线语义。任务身份、查询过滤与返回字段 SHALL 按 contracts.md 一致实现。

#### Scenario: 未确认修复直接验证
- **WHEN** 当前修复发布 B 完整且双端环境就绪
- **THEN** SHALL 为同一 B 创建双端任务，内部部署固定 B，不要求前置 x86、扫描、报告或基线先确认

#### Scenario: 明确历史或错误期望
- **WHEN** 请求选择 HISTORY 或显式期望与 CURRENT 不一致
- **THEN** SHALL 分别冻结授权历史输入或返回冲突，不静默回退基线

#### Scenario: 新旧构建身份边界
- **WHEN** 历史构建缺少新验证身份或隔离部署事实
- **THEN** SHALL 保留历史读取和产物下载，标明 LEGACY_IDENTITY_UNVERIFIED；需要新契约的测试 SHALL 返回 BUILD_VALIDATION_IDENTITY_UNAVAILABLE 并要求重建
