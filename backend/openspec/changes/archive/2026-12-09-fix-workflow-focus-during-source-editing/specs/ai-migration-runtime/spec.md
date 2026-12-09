## MODIFIED Requirements

### Requirement: 工作流迁移状态必须校验输入和发布适用性
overview SHALL 按项目、冻结源码 revision/项目基线提交、报告 ID/Context 和既有投影身份确定迁移运行是否适用于当前流程，使用匹配输入的最新运行，不得直接采用项目任意最近运行。当前有效活动运行 SHALL 提供迁移修复导航焦点，临时编辑占用与实际新提交 SHALL 分别判定。仅改变只读派生状态，MUST NOT 改变迁移条目选择、创建门禁、个人模型绑定或执行恢复规则。

#### Scenario: 当前运行与历史运行混排
- **WHEN** 项目最新历史记录属于其他源码或已替换报告，另有匹配当前输入的运行
- **THEN** SHALL 确定性选择当前输入的最近运行；同输入最新失败/重试不得被更早成功掩盖
- **AND** 无匹配运行时 SHALL 返回 PENDING 和可解释原因，canStart 由既有资格计算，不借用历史成功/失败/运行中状态

#### Scenario: 同源码替换报告
- **WHEN** 源码不变但 reportId、Context 或既有执行输入投影身份已不匹配
- **THEN** 旧运行 SHALL 不使当前节点 DONE，返回 AI_MIGRATION_CONTEXT_CHANGED；创建资格 SHALL 仍由当前有效报告、可投影条目、个人绑定和源码门禁决定，不新增确认清单前置

#### Scenario: 身份信息不完整
- **WHEN** 无法从现有持久元数据确定运行输入身份
- **THEN** SHALL 保留其历史详情，不猜测为当前完成，返回 AI_MIGRATION_INPUT_IDENTITY_UNAVAILABLE；overview SHALL 不因缺少记录而抛出未处理异常

#### Scenario: 自身写会话
- **WHEN** 当前迁移任务持有有效项目写会话及 attempt 租约，固定输入受到现有协议保护，工作区为 EDITING
- **THEN** 该迁移节点 SHALL 为 RUNNING；未发布不同项目提交且无需恢复时 SHALL 推荐 ai-migration，保留当前基线的有效扫描及报告；新冲突任务仍被阻止，其他任务或历史会话 MUST NOT 借此获得资格
- **AND** overview 查询 MUST NOT 触发执行、模型请求、发布恢复或修改任务

#### Scenario: 修复成功发布后确认基线
- **WHEN** 迁移结果发布到项目 head 并随后被用户确认为新基线
- **THEN** 发布后、确认前节点 SHALL 表达 SOURCE_BASELINE_PENDING；确认后旧运行 SHALL 仍属于原输入，不能仅因项目 resultCommit 等于新 baseline 判定新轮 DONE
- **AND** run.status、运行级 base/result、项目发布映射、原报告及固定 diff SHALL 保持真实可追溯

#### Scenario: 无变化及部分成功
- **WHEN** 有效运行成功但未改变源码，或按原协议合法部分成功
- **THEN** 无变化 SHALL 不生成候选提交；当前身份仍有效时可返回执行 DONE，但 SHALL 保留逐项结果及未完成事实，不表示全部问题已修复或构建测试成功

#### Scenario: marker、回滚与发布恢复
- **WHEN** 仅生成运行 marker、失败/取消的局部修改、运行级回滚，或项目发布尚未完成
- **THEN** SHALL 依据真实项目发布记录判定源码更新，不从运行 Git HEAD 推断项目 head；成功发布新项目提交后才适用候选基线门禁
- **AND** 自身已发布后的终态恢复 SHALL 继续复用原恢复协议，不因新的第五来源或自身状态变化重新调用模型

#### Scenario: 领取租约前的当前运行
- **WHEN** 工作区 READY 且当前输入匹配的任务为 PENDING、QUEUED 或 RUNNING，尚未获得编辑租约
- **THEN** SHALL 推荐 ai-migration，不以缺少会话误判为无当前任务；既有任务幂等及重复启动保护 SHALL 保留

#### Scenario: 无效会话不得冒充当前执行
- **WHEN** 会话过期、task 已终态、attempt 被替换，或项目/actor/task/runId/head/version/generation/报告投影身份不匹配
- **THEN** SHALL 不把它作为当前活动迁移抢占推荐；未释放租约仍按编辑占用禁止冲突任务，不提示无依据的新基线
- **AND** 普通有项目访问权限的非触发者 SHALL 获得相同真实运行结论，不读取或暴露个人密钥

#### Scenario: 发布前失败和取消
- **WHEN** 当前运行失败或取消但从未登记不同项目 head
- **THEN** SHALL 保留任务真实终态并走现有安全清理，不能因运行候选修改或 marker 产生基线确认提示
- **AND** 租约释放后 SHALL 重新计算真实主线资格；清理前不得伪造 RUNNING

#### Scenario: 发布后收尾失败
- **WHEN** 已登记不同项目 head 后任务终态更新、ref 或投影收尾失败
- **THEN** SHALL 以真实发布记录展示候选或恢复状态，不能仅以任务未成功取消已公开的新基线事实
- **AND** 恢复 SHALL 复用原操作与输入身份，不重跑模型或重复发布
