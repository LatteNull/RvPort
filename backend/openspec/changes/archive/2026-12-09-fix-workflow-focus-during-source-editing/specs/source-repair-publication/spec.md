## MODIFIED Requirements

### Requirement: 源码事件后的权威工作流读取必须与提交事实一致
后端 SHALL 复用 SOURCE_WORKSPACE_UPDATED、SOURCE_COMMIT_UPDATED 和 SOURCE_BASELINE_UPDATED，在事实事务中登记事件并于提交后广播。overview SHALL 在一致读取中返回源码身份、当前节点、报告/清单资格和事件游标，不得混用不同工作区版本。

#### Scenario: 人工或AI提交后刷新
- **WHEN** 人工保存或 AI 发布提交成功且客户端收到源码提交事件
- **THEN** 新发起的 overview 查询 SHALL 对应该 workspaceVersion 或更高版本，返回一致的 BASELINE_PENDING 门禁或后续状态；历史任务终态 SHALL 不变
- **AND** 事件 SHALL 包含既有源码版本和重新查询标记，不携带完整源码、报告、diff、内部路径或凭据

#### Scenario: 确认及自动链
- **WHEN** 用户确认最新基线并选择仅确认、KB后普通报告或KB后AI增强报告
- **THEN** 基线事件后 overview SHALL 以新 revision/generation 计算节点和实际自动链进度，不沿用旧 DONE，不由查询额外创建任务

#### Scenario: 并发读取与发布失败
- **WHEN** 查询与发布/确认并发，或写事务失败
- **THEN** 并发查询 SHALL 返回完整旧快照或完整新快照，失败事务不得广播成功；不得返回新源码身份配旧当前完成的混合响应

#### Scenario: 重放与乱序
- **WHEN** 提交/确认请求幂等重放，或 SSE 断线重放、重复/乱序到达
- **THEN** SHALL 不重复生成提交或任务，客户端按既有游标和重新查询合同获得当前状态，不依赖旧事件载荷直接覆盖新状态

#### Scenario: 权限与历史访问
- **WHEN** 源码变化后用户访问旧报告、固定源码或修复 diff，或其他账号请求项目 overview/SSE
- **THEN** 已授权历史访问 SHALL 保留固定版本内容；所有查询和订阅 SHALL 继续执行项目访问校验，不因新状态投影泄露跨项目事实

#### Scenario: 领取编辑租约后刷新
- **WHEN** 无候选提交的 READY 工作区因当前迁移领取租约变为 EDITING 并发出 SOURCE_WORKSPACE_UPDATED
- **THEN** 刷新 SHALL 保留已确认基线有效结果，推荐当前有效 ai-migration 并禁用冲突新动作
- **AND** SHALL 返回 hasPendingBaseline=false、canConfirmBaseline=false，不将租约版本增长解释为新源码提交

#### Scenario: 放弃取消失败和无源码变化
- **WHEN** 发布前放弃/失败/取消清理，或校验结果为 NO_CHANGES
- **THEN** SHALL 沿用 SOURCE_WORKSPACE_UPDATED 表达租约释放，不发送 SOURCE_COMMIT_UPDATED 或创建空提交
- **AND** 刷新 SHALL 按实际 head/base 与各域 Context 重新计算；原来没有候选时不提示新基线，原有候选不得丢失

#### Scenario: 发布收尾恢复
- **WHEN** 数据库已登记不同 head 而 ref 或任务终态收尾失败
- **THEN** 事件与查询 SHALL 保留真实提交事实，恢复期间 canConfirmBaseline=false；恢复成功后按实际候选恢复确认资格
- **AND** 重试及 SSE 补发不得重复生成项目提交/任务，不能因任务失败把已发布提交假装不存在
