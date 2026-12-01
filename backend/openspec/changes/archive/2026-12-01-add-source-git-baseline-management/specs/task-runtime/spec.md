## MODIFIED Requirements

### Requirement: 项目级 SSE 必须通知项目上下文变更
任务运行时 SHALL 通过项目级 SSE 通道发布项目上下文变更事件，通知源码分析基线、源码资格、运行环境选择和环境配置版本等后续节点事实来源变化。

#### Scenario: 源码版本激活后发布上下文事件
- **WHEN** 首次初始化或显式最新基线确认成功切换 active source revision
- **THEN** 后端 SHALL 在同一事务持久化关联 projectId 的 `project.context.changed`，变化字段包含 active source revision
- **AND** 事件 SHALL 在事务提交后发布；只发布候选提交时 MUST NOT 谎报 active source revision 已切换

#### Scenario: 运行环境选择更新后发布上下文事件
- **WHEN** 项目的 source x86 或 target riscv 运行环境选择被更新
- **THEN** 后端 SHALL 持久化 `project.context.changed`，标识 runtime environment selection 或 environment config version
- **AND** 事件 SHALL 在事务提交后通过项目级 SSE 发布

#### Scenario: 上下文事件可以没有任务 ID
- **WHEN** 项目上下文变化不是由具体任务生命周期表达
- **THEN** 后端 SHALL 允许没有 taskId 和 taskType，MUST NOT 伪造业务任务

#### Scenario: 上下文事件触发前端重读事实接口
- **WHEN** 客户端收到 `project.context.changed`
- **THEN** SHALL 能根据元数据重读 overview、readiness、列表或详情
- **AND** 后端 MUST NOT 通过该事件返回完整项目、源码、环境配置或报告

## ADDED Requirements

### Requirement: 项目级 SSE 必须区分源码提交基线和工作区变化
后端 SHALL 复用项目 SSE 持久事件及重放设施，提供 `source.commit.updated`、`source.baseline.updated`、`source.workspace.updated`，携带可去重的 eventId、workspaceVersion、baselineGeneration、固定提交摘要及双语说明，不传输代码、密钥或内部路径。

#### Scenario: 修复发布与基线确认
- **WHEN** 修复成功登记或用户成功确认最新基线
- **THEN** SHALL 在对应事实事务中分别写提交或基线事件，提交事件保留旧 baseline，确认事件携带旧新基线
- **AND** SHALL 在事务提交后广播，同一业务幂等重试不重复写同类事件

#### Scenario: 崩溃重连和乱序
- **WHEN** 广播失败、Worker 重启或客户端断线重连
- **THEN** SHALL 能按既有游标重放持久事件，允许至少一次传输，支持客户端按 eventId 去重和 workspaceVersion 忽略旧状态
- **AND** 数据库登记失败 SHALL 不出现可见成功更新事件

#### Scenario: 项目隔离与无任务人工操作
- **WHEN** 访问另一用户无权查看项目的 SSE 或提交元数据
- **THEN** SHALL 拒绝访问；合法人工保存事件允许 taskId 为空，来源与 actor 由服务器确定

### Requirement: 报告确定性输入及资源错误必须保留诊断且不可自动重试
后端 SHALL 将报告输入非法、固定对象校验失败、实际资源配额超限和累计预算耗尽作为类型化不可自动重试错误，跨报告运行时、Worker、队列重投及恢复保留业务错误码和安全诊断；MUST NOT 包装为通用HANDLER_FAILED后重复执行相同输入。

#### Scenario: 一次终态与诊断
- **WHEN** 报告在准备或运行时确定输入/资源错误
- **THEN** SHALL 一次进入明确失败终态，消息重复投递不再调用Agent；任务和报告保留阶段、适用用量/限额/单位、相关item/batch、已验证进度、retryable=false及双语恢复说明。
- **AND** 日志与API MUST NOT 输出完整证据、源码、凭据或服务器路径，尚未遍历完的大小 SHALL 标记下界。

#### Scenario: 临时故障仍可恢复
- **WHEN** 网络或模型临时故障满足现有重试条件，且剩余任务预算和attempt允许
- **THEN** SHALL 有上限地重试并复用合法检查点，继续累计资源预算；不因新增不可重试分类而禁止所有报告错误恢复。

#### Scenario: 已知资源阻塞提前提示
- **WHEN** 已有可信输入统计明确超过执行资源限额
- **THEN** readiness SHALL 返回EXECUTION类AI阻塞和独立inputBudget，普通报告不受该AI限制；创建时复查，读取资格不执行Agent或展开整份大快照。
- **AND** 无可信统计 SHALL 标为UNKNOWN，由Worker校验，不宣称已验证可执行。
