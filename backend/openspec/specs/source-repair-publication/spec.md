# source-repair-publication 规范

## Purpose

规定人工和 AI 修复共享的隔离会话、租约围栏、运行与项目提交映射，以及可恢复发布、审计和事件一致性。

## Requirements

### Requirement: 人工和AI修复必须共用受控提交发布协议
后端 SHALL 提供人工修复保存适配器及 AI Worker 内部发布端口，共用会话、提交登记、审计和事件机制。提交只推进 head，MUST NOT 自动推进基线或伪造修复成功验证。

#### Scenario: 人工保存
- **WHEN** 授权用户在有效会话内保存文件修改
- **THEN** SHALL 校验预期内容和路径，生成一个有效提交、记录 MANUAL_REPAIR 和实际操作者；无变化返回 NO_CHANGES。

#### Scenario: AI 发布
- **WHEN** 真实执行上下文持有有效会话和 attempt 租约，并发布候选结果提交
- **THEN** SHALL 校验任务/项目/操作者、冻结报告输入、运行基线及已验证结果的 source 子树，生成 expectedHead 的单父项目提交并登记 AI_REPAIR；运行提交无需是项目提交的后代，不信任客户端声明的 actor 或路径。

#### Scenario: 接入已有AI迁移执行
- **WHEN** 本 change 完成交付
- **THEN** SHALL 在现有迁移创建、执行、结果校验、终态和恢复流程调用发布端口，以真实容器集成验收；不增加无鉴权回调或公开调试路由。

#### Scenario: 运行marker与项目提交分离
- **WHEN** 运行产生无改动 marker 或未经结果校验的 agent-finish 提交
- **THEN** SHALL 保留运行审计但不发布项目提交；有效结果无源码变化返回 NO_CHANGES，部分成功保留逐项未完成事实，失败/取消的部分修改不得自动发布。

#### Scenario: 发布映射及重试
- **WHEN** 校验成功的运行 source 子树发布至项目
- **THEN** SHALL 保存 runId、运行 base/result SHA、结果版本、树摘要与项目 base/result SHA/revision 的唯一映射，只纳入源码，不包含运行元数据；重复发布返回同一映射。

### Requirement: 修复会话必须隔离写入并保护并发提交
后端 SHALL 使用独立候选工作目录、项目级持久租约与 fencing 控制写入，MUST NOT 修改任何已发布基线目录。基线确认、导入和修复发布 SHALL 互相执行一致的 CAS 校验。

#### Scenario: 同时保存与确认
- **WHEN** 两个请求从相同 expectedHead 开始保存或确认
- **THEN** SHALL 只允许一个符合最新租约和版本的操作发布，另一个明确冲突且不覆盖代码。

#### Scenario: 失效Worker晚到
- **WHEN** Worker 重启、任务取消或新 attempt 已替换旧租约
- **THEN** 旧会话发布 SHALL 被拒绝，即使结果 commit 已在磁盘存在。

#### Scenario: 放弃及非受控修改
- **WHEN** 用户放弃未发布会话
- **THEN** SHALL 只清理该候选空间，保留已发布提交并恢复对应 READY/BASELINE_PENDING。
- **WHEN** 检测到不可信脏状态或对象缺失
- **THEN** SHALL 进入 RECOVERY_REQUIRED，禁止基线确认及新分析。

### Requirement: 提交发布必须可恢复并与事件登记一致
后端 SHALL 在 Git 准备操作日志、对象保护与数据库发布事务之间建立可恢复协议，并使用幂等 operationId 保证登记唯一。

#### Scenario: 数据库发布前崩溃
- **WHEN** Git 对象已创建但提交登记事务未成功
- **THEN** 对象 SHALL 不作为已发布 head 展示，不发送成功事件；恢复后校验身份再继续或清理未引用候选。

#### Scenario: 数据库发布后广播或ref更新失败
- **WHEN** 提交事实及事件已持久化，但广播或展示 ref 更新失败
- **THEN** SHALL 保留成功事实、按日志重建 ref并允许 SSE 补发，不重复生成提交或回滚已确认历史。

#### Scenario: 重复发布
- **WHEN** 同一会话相同 operationId 和请求内容重放
- **THEN** SHALL 返回原提交范围与版本；异体重放 SHALL 拒绝，审计及事件不得重复写入。

#### Scenario: 自身状态变化与恢复
- **WHEN** 当前任务持有自己的 EDITING 租约，或已发布后恢复尚未完成的 ref/投影/终态
- **THEN** SHALL 按所属会话及持久发布操作恢复，不能因自己造成的 EDITING/head/第五来源变化拒绝自身或重跑模型；其他操作造成的身份替换仍拒绝
