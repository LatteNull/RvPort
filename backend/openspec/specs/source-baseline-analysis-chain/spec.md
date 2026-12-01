# source-baseline-analysis-chain 规范

## Purpose

规定用户确认最新源码基线后的可选知识库扫描与报告任务链、固定输入、操作者继承、幂等投递及恢复规则。明确任务失败、重复消息、临时编辑和基线变化时的处理边界，避免自动流程覆盖人工工作或借用旧结果。

## Requirements

### Requirement: 基线确认必须显式选择后续操作
后端 SHALL 支持 NONE、KB_STANDARD、KB_AI_ENHANCED 三种模式，默认 NONE。基线确认与自动链登记 SHALL 原子持久化，运行失败不得回滚已成功基线。

#### Scenario: 仅设置基线
- **WHEN** 确认请求选择 NONE
- **THEN** SHALL 只更新基线、审计及事件，不创建 KB 或报告任务。

#### Scenario: 自动流程配置校验
- **WHEN** 确认请求选择自动 KB 及报告
- **THEN** SHALL 固定扫描选项、报告模式和操作者；可预判配置不足时整体拒绝并保持原基线，不静默降级。

### Requirement: 自动链必须只消费当前确认对应的真实结果
链 SHALL 依次执行 KB、报告，固定 confirmationId、baselineGeneration、revision、commit、分析输入身份及具体 run/task。MUST NOT 因消息重放或 latest 变化而重复执行逻辑步骤或借用旧结果。

#### Scenario: KB合法成功且无发现
- **WHEN** 本链 KB 发布可纳入报告的成功结果，包含合法零发现结果
- **THEN** SHALL 生成指定模式报告，至少固定本链 KB run，可同时选择同一基线的其他有效来源并冻结 manifest。

#### Scenario: 扫描失败或没有合法发布
- **WHEN** KB 失败、取消、超时或没有合法发布结果
- **THEN** SHALL 停止报告步骤，记录实际错误，不使用旧基线扫描或其他 KB latest 伪造成功。

#### Scenario: 基线或代码更新
- **WHEN** 等待/运行期间出现新 head、基线 generation 改变或人工报告状态已替代链输入
- **THEN** SHALL 停止过期链后续动作并表达 SUPERSEDED，已完成任务保留原身份，不覆盖人工工作。

#### Scenario: KB运行期间人工修改报告
- **WHEN** 基线确认后、KB 完成前出现独立报告请求或人工草稿修改
- **THEN** SHALL 以确认时保存的报告生成序号、草稿版本和 migrationProjectionVersion 检测冲突，停止旧链，不能在准备报告步骤时才重新选择状态作为原基准；迁移回写亦须按版本参与并发判定。

#### Scenario: 临时编辑后放弃
- **WHEN** 链因 EDITING 暂停，随后会话放弃且 head、baselineGeneration、分析配置和报告并发基准均未变化
- **THEN** SHALL 允许原确认者恢复 BLOCKED 链，不能仅因 workspaceVersion 增加判为永久过期。

### Requirement: 派生任务必须继承确认者身份并可幂等恢复
自动派生和自动重试 SHALL 使用原基线确认者的个人模型与 Agent 配置及任务身份，MUST NOT 使用项目创建者、管理员或 Worker 身份替代。恢复 SHALL 以持久状态和唯一约束为准。

#### Scenario: Worker重启和重复消息
- **WHEN** 投递后进程崩溃或同一步骤重复被消费
- **THEN** SHALL 从确认及 chain 状态恢复，至多存在一个有效步骤任务；attempt 更换不改变输入和操作者。

#### Scenario: 报告失败后恢复
- **WHEN** 原确认者请求恢复失败链且基线、head 及输入仍匹配
- **THEN** SHALL 从失败步骤继续，保留已成功 KB 和基线，不重复建基线或越过配置校验。

#### Scenario: 其他用户操作
- **WHEN** 其他用户尝试恢复原确认者的链
- **THEN** SHALL 拒绝借用原个人配置；有项目权限的用户可另行发起自己的独立任务，采用新的触发者身份。
