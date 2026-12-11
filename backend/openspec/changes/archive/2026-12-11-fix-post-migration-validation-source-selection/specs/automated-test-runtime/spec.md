## MODIFIED Requirements

### Requirement: 自动化测试运行时必须支持远程测试执行和日志回收
自动化测试运行时 SHALL 基于关联构建运行或项目当前运行环境配置确定远程测试环境，并 SHALL 回收测试输出、退出码、stdout/stderr 日志和用户指定的测试报告产物。

测试 SHALL 继承成功 BOTH 构建的验证身份、模式、部署与环境；workingDirectory 缺省从该构建部署根执行，相对子目录限于根内，绝对路径仅在证明属于同根后兼容转换，执行前 realpath 校验。请求不得覆盖构建版本、角色或环境。

#### Scenario: 创建远程测试任务
- **WHEN** 用户基于项目、源码版本、构建运行和测试命令创建自动化测试任务
- **THEN** 后端 SHALL 创建 `AUTOMATED_TEST` 任务
- **AND** 后端 SHALL 从关联构建运行确定测试环境
- **AND** 后端 SHALL 校验构建运行属于同一项目、同一源码版本且属于当前环境配置版本
- **AND** 后端 SHALL 创建或预留关联的测试运行记录
- **AND** 任务输入 SHALL 包含 `projectId`、`sourceRevisionId`、环境 ID、环境配置版本、必需 `buildRunId`、测试命令或脚本引用、从关联构建确定的目录引用和受控相对子目录、超时配置、可选 `environmentVariables` 和可选 `reportTargets` 数组
- **AND** 任务输入 MUST NOT 包含明文凭据、服务器真实路径或完整日志

#### Scenario: 执行远程测试
- **WHEN** worker 处理自动化测试任务
- **THEN** worker SHALL 在任务输入确定的远程环境执行测试脚本或命令
- **AND** worker SHALL 记录退出码、状态、开始时间、结束时间、stdout 日志和 stderr 日志
- **AND** worker SHALL 将测试输出写入任务日志事件和完整日志文件元数据
- **AND** worker SHALL 在命令结束后按报告回收规则回收测试报告产物

#### Scenario: 测试任务状态
- **WHEN** 远程测试命令完成
- **THEN** 如果退出码为 0，任务 SHALL 标记为 `SUCCEEDED`
- **AND** 如果退出码非 0 或运行失败，任务 SHALL 标记为 `FAILED`
- **AND** 如果任务被取消，任务 SHALL 标记为 `CANCELLED`
- **AND** 如果任务超时，任务 SHALL 标记为 `TIMEOUT`

#### Scenario: 请求不再提交环境 ID
- **WHEN** 用户创建自动化测试任务
- **THEN** 请求 MUST NOT 要求提交 `environmentId`
- **AND** 后端 MUST NOT 让请求体中的 `environmentId` 覆盖关联构建运行确定的环境

### Requirement: 自动化测试节点必须自动衔接测试结果比较
自动化测试运行时 SHALL 保存测试结果比较所需的最小引用，并 SHALL 在同一自动化测试节点两侧运行完成后自动触发比较流程。

同一测试批次 SHALL 固定 sourceIdentity、mode、buildBatchId 和对应双端构建/部署引用，禁止跨批次拼接；自动比较沿用原触发者个人配置并继承精确两条测试和验证模式，HISTORY 不能驱动当前链。测试失败仍可按既有终态规则产生比较，但不能据此将当前闭环判为完成。

#### Scenario: 保存比较输入引用
- **WHEN** 自动化测试任务完成
- **THEN** 后端 SHALL 保存退出码、状态、stdout 日志引用、stderr 日志引用、输出摘要和报告 artifact 摘要
- **AND** 这些引用 SHALL 足以让测试结果比较任务读取或下载原始材料

#### Scenario: 自动化测试不依赖比较模型
- **WHEN** 该测试批次原触发者的 `TEST_LOG_COMPARE` 阶段没有绑定模型 profile 或模型不可用
- **THEN** 自动化测试任务 SHALL 继续允许创建和执行
- **AND** 后端 MUST NOT 因 AI 配置缺失改变测试运行状态

#### Scenario: 两侧测试完成后自动触发比较
- **WHEN** 同一自动化测试节点的 source 和 target 测试记录均进入 `SUCCEEDED`、`FAILED` 或 `TIMEOUT`
- **THEN** 后端 SHALL 自动创建或更新该节点关联的测试比较运行
- **AND** 如果该批次原触发者的个人比较模型可用，后端 SHALL 自动投递 `TEST_LOG_COMPARE` 任务
- **AND** 如果该批次原触发者的个人比较模型不可用，后端 SHALL 保存比较不可用摘要供前端展示

#### Scenario: 自动化测试节点使用批次关联两侧结果
- **WHEN** 用户点击一次自动化测试节点开始执行
- **THEN** 后端 SHALL 为该次节点运行生成稳定批次标识
- **AND** source 和 target 两侧测试记录 SHALL 保存同一批次标识
- **AND** 自动比较 SHALL 只在同一批次内匹配 source 和 target 测试记录

#### Scenario: 测试被取消时不执行比较
- **WHEN** 同一自动化测试节点任一侧测试记录进入 `CANCELLED`
- **THEN** 后端 SHALL 保存测试真实状态
- **AND** 后端 SHALL 将比较摘要标记为不可比较或取消
- **AND** 后端 MUST NOT 投递 agent 比较任务
#### Scenario: 批次触发者继承
- **WHEN** 同一批次两侧结果完成并自动派生比较
- **THEN** 比较 SHALL 继承该批次持久化的原触发者，在派生时解析其个人绑定
- **AND** MUST NOT 采用查询页面的用户、最后完成任务的 worker 身份或项目所有者
- **AND** 批次触发者缺失或相互冲突 SHALL 记录不可用原因，不投递模型任务

#### Scenario: 手动重新触发测试
- **WHEN** 另一有权用户手动重新触发自动化测试
- **THEN** SHALL 创建新批次并记录新触发者，其自动派生比较 SHALL 使用新触发者的配置
- **AND** 原批次和比较的触发者审计 MUST NOT 被改写

### Requirement: 自动化测试必须提供 latest
自动化测试领域 SHALL 提供当前 Context 下的 latest 接口，返回最新测试批次和测试结果比较摘要。

latest SHALL 返回领域 validationContext 和 analysisContext，context.sourceRevisionId 为验证目标；不得以 active revision 排除合法候选测试，也不得以先过滤成功掩盖最新活动/失败批次。

#### Scenario: 查询自动化测试 latest
- **WHEN** 已登录用户调用 `GET /api/projects/{projectId}/automated-tests/latest`
- **THEN** 后端 SHALL 返回统一 latest 外壳
- **AND** `execution` SHALL 指向当前修复验证源码身份和运行环境身份下最新自动化测试批次
- **AND** `result` SHALL 包含 x86 与 RISC-V 测试运行摘要、日志入口、报告目标和最近测试结果比较摘要

#### Scenario: 自动化测试 latest 无比较结果
- **WHEN** 自动化测试已完成但模型或 agent 配置不可用导致比较未执行
- **THEN** latest SHALL 仍返回测试执行结果
- **AND** `result` SHALL 明确比较不可用原因

### Requirement: 自动化测试 readiness 必须依赖构建验证
项目级 readiness 在 `stageId=test` 时 SHALL 返回自动化测试所需的构建验证前置条件。

此处当前 Context SHALL 为统一修复验证上下文；双端必须同 sourceIdentity、同 mode=CURRENT、同 buildBatchId、各自可信部署且环境匹配。SOURCE_ONLY、HISTORY、旧身份不完整记录及不同批次不得满足前置。EDITING 或恢复阻塞时禁止新建测试但保留已有结果事实。

#### Scenario: 构建验证已成功
- **WHEN** 当前 Context 下存在成功的双环境构建验证
- **THEN** `BUILD_VALIDATION` prerequisite SHALL 返回 `SATISFIED`
- **AND** `referenceId` SHALL 指向构建验证记录或批次

#### Scenario: 构建验证缺失
- **WHEN** 当前 Context 下没有双环境构建验证记录
- **THEN** `BUILD_VALIDATION` prerequisite SHALL 返回 `MISSING`
- **AND** `reasonCode` SHALL 为 `BUILD_VALIDATION_MISSING`

#### Scenario: 构建验证失败
- **WHEN** 当前 Context 下最近一次双环境构建验证失败
- **THEN** `BUILD_VALIDATION` prerequisite SHALL 返回 `FAILED`
- **AND** `reasonCode` SHALL 为 `BUILD_VALIDATION_FAILED`

#### Scenario: 单侧成功不足
- **WHEN** BOTH 仅一端成功，另一端缺失、运行中或失败
- **THEN** BUILD_VALIDATION SHALL 不为 SATISFIED，返回双方状态和原因，不选成功一侧代替完整验证。

#### Scenario: 旧测试不能充当构建前置
- **WHEN** 存在历史测试成功但当前源码/环境的对应构建验证不可用
- **THEN** SHALL 仍按当前双端构建判断，禁止使用 test run ID 或测试状态填充 BUILD_VALIDATION。

#### Scenario: 分析阶段没有前置构建
- **WHEN** 没有 SOURCE_ONLY，但当前 BOTH 已成功且对应测试配置有效
- **THEN** SHALL 允许自动化测试，保持构建验证在测试之前，验证项目、源码、环境和所关联构建的成功状态。

## ADDED Requirements

### Requirement: 测试必须继承构建的部署目录与验证身份
测试 SHALL 绑定成功 BOTH 构建的 sourceIdentity、revision、buildRun/buildBatch、deployment、环境及模式；默认工作目录 SHALL 为该构建部署根。请求只能选择受控子目录，不得改变输入身份。

#### Scenario: 缺省与相对子目录
- **WHEN** workingDirectory 缺省、空白、点或合法相对目录
- **THEN** SHALL 在关联构建根或其对应子目录执行，记录相对目录，不退回 SSH 默认目录

#### Scenario: 绝对目录和符号链接
- **WHEN** 请求绝对目录不属于关联构建，或相对目录逃逸、执行前 realpath 越界或目录缺失
- **THEN** SHALL 返回明确路径错误，不执行测试或从其他目录回收报告；兼容绝对路径只有证明属于本根时才能转换成相对目录

#### Scenario: 测试批次与角色冲突
- **WHEN** source/target 两端来自不同 buildBatch、sourceIdentity、模式、环境身份或显式角色与构建不符
- **THEN** SHALL 拒绝配对，不生成当前比较，不以相同 revision 掩盖产物不同

#### Scenario: 历史测试和当前测试
- **WHEN** 用户请求 HISTORY 测试合法历史成功构建
- **THEN** SHALL 固定历史构建及部署，衍生比较也标记历史；CURRENT 请求不能引用过期或 HISTORY 构建

#### Scenario: 测试并发与重复消费
- **WHEN** 同一构建已有运行中的测试，或完成任务被重复投递
- **THEN** SHALL 串行保护该产物使用，重复终态不再执行，失败和超时释放本 attempt 租约且不释放他人租约
