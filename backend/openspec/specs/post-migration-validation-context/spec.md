# 修复后验证源码上下文规范

## Purpose

规定分析基线与修复验证源码的独立身份、当前及历史选择、发布恢复、回滚、基线确认、并发执行和质量验收边界。

## Requirements

### Requirement: 分析基线与修复验证源码必须独立解析
后端 SHALL 保留 active revision 的分析语义，并为后续 BOTH 构建、测试和验证聚合提供独立 validationContext。验证目标 SHALL 由服务端可信发布事实解析，MUST NOT 自动确认基线或从最新成功任务、运行仓库 HEAD、未提交工作目录猜测。

#### Scenario: 修复已发布但基线未确认
- **WHEN** 项目基线为 A，当前 HEAD 为完整发布的 AI_REPAIR 或 MANUAL_REPAIR 版本 B
- **THEN** 分析上下文 SHALL 仍为 A，当前验证上下文 SHALL 为 B，BOTH 构建可在环境和配置就绪时发起
- **AND** SOURCE_ONLY、四类扫描及报告 SHALL 保持原分析基线和门禁，不因 B 可验证而放行新分析

#### Scenario: 没有修复候选
- **WHEN** 工作区 READY 且 HEAD 等于已确认基线
- **THEN** 验证 SHALL 选择该固定 revision，有修复发布来源时保持原 sourceIdentity，无来源时使用 BASELINE 身份

#### Scenario: 后续导入或损坏候选
- **WHEN** 未确认 HEAD 为导入来源，或固定快照、项目记录、发布操作及必要 AI 映射不能闭合
- **THEN** SHALL 明确阻塞，分别提示需确认或需恢复，不能回退旧基线、旧修复或放行任意 revision

### Requirement: 验证身份必须冻结并区分当前与历史模式
后端 SHALL 保存项目、固定 revision、commit/tree、发布来源、sourceIdentity、模式和环境身份；CURRENT 默认解析一次并校验显式期望，HISTORY 必须显式选择授权且可信的历史 revision。历史验证 MUST NOT 参与当前推荐或完成判定。

#### Scenario: 旧客户端显式指定旧基线
- **WHEN** CURRENT 请求的 sourceRevisionId 或 expectedValidationSourceIdentity 与当前目标不符
- **THEN** SHALL 返回 409 SOURCE_VALIDATION_SOURCE_MISMATCH 或 SOURCE_VALIDATION_SUPERSEDED，且不创建任务、运行或消息，不静默换源码

#### Scenario: 合法历史验证
- **WHEN** 有权限用户显式 HISTORY 选择同项目已确认历史或完整发布修复
- **THEN** SHALL 冻结所选 revision，构建、测试和衍生比较保持 HISTORY；不能因该 revision 恰好成为当前而自动升级模式

#### Scenario: 跨项目或伪造来源
- **WHEN** 请求引用他人项目、任意运行 commit、未登记 revision 或伪造发布身份
- **THEN** SHALL 沿用权限拒绝或可信输入错误，不泄露受害对象，不创建部署或远程副作用

### Requirement: 发布终态与任务终态必须分别决定验证资格
验证目标 SHALL 依据正式发布和恢复事实，不以 AI task 成功与否代替源码发布。编辑与恢复期间 SHALL 保留可说明的历史目标，但禁止新建当前验证。

#### Scenario: 无变更或发布前失败取消
- **WHEN** 修复 NO_CHANGES、发布前失败或取消且编辑租约已释放
- **THEN** SHALL 保持先前正式验证身份，不创建空候选，不清除先前尚未确认的修复

#### Scenario: 发布后收尾失败
- **WHEN** 新源码已完整登记、发布操作 COMPLETED 且必要映射完整，但外层任务日志或摘要收尾失败
- **THEN** SHALL 允许固定该新源码验证，保留失败任务事实，不撤销发布或回退旧源码

#### Scenario: 发布待恢复
- **WHEN** 操作为 REGISTERED/RECOVERY_REQUIRED、工作区待恢复或必要映射缺失
- **THEN** SHALL 返回 SOURCE_VALIDATION_PUBLICATION_INCOMPLETE 并禁止启动；恢复完成后同一身份可用，不重复创建提交

### Requirement: 回滚和基线确认必须遵守固定验证身份
后端 SHALL 沿用向前回滚协议，以实际项目发布识别新目标。确认同一修复提交只改变分析基线，不得凭 baselineGeneration 或来源显示变化使既有验证假失效。

#### Scenario: 确认同一已验证修复
- **WHEN** B 的验证链已存在且用户确认 B 为分析基线，环境未变
- **THEN** SHALL 保留 B 的 sourceIdentity、构建、测试和比较有效性；扫描/报告继续按原基线切换规则更新

#### Scenario: 回滚或再次修复形成不同 revision
- **WHEN** 运行产生实际项目发布 C，或另一修复发布 D
- **THEN** 当前验证 SHALL 选择新发布，B 的验证保留历史；即便 C 的 tree 等于旧基线也不冒用旧提交成功

#### Scenario: 仅运行视图回滚
- **WHEN** 回滚只改变运行 marker 或未提交工作树，没有新的项目发布
- **THEN** SHALL 保持项目验证身份，不把运行仓库 marker 当项目提交

### Requirement: 验证创建执行与重试必须保持并发身份
双端构建 SHALL 在项目锁保护下冻结同一身份、批次和环境；任务重试 SHALL 使用原快照并遵守 attempt fencing。永久身份错误 MUST NOT 自动重试；读取和 SSE MUST NOT 创建执行。

#### Scenario: 幂等请求重投
- **WHEN** 同一操作者、项目、操作与 Idempotency-Key 重复相同规范化请求
- **THEN** SHALL 返回原双端批次；不同请求同键返回 409，不创建额外任务
- **AND** HEAD 已变化时原幂等映射仍不改变，SHALL 返回原批次及陈旧事实而非重新选取新源码

#### Scenario: 排队与执行中被替代
- **WHEN** CURRENT 任务排队时其输入已被新提交或环境替代
- **THEN** 启动前 SHALL 以明确冲突结束，不执行另一版本
- **AND** 已实际开始的固定输入任务可保存原事实，完成时只作为历史，不能覆盖新当前状态

#### Scenario: 重复投递与恢复
- **WHEN** 相同任务消息重复投递或 Worker 重启恢复
- **THEN** SHALL 校验原冻结身份，成功终态不重复执行或覆盖产物；旧 attempt 不得发布结果

### Requirement: 新验证语义必须提供独立质量与版本证据
实现 SHALL 在 Docker 运行正常、边界、异常单元，整体及受影响模块行/分支覆盖率各至少 90%，包含未加载自有代码；完整 Compose SHALL 使用独立本地资源，保留真实版本内容及清理证据。

#### Scenario: 实际执行迁移后内容
- **WHEN** 基线 A 输出 BEFORE，正规发布的修复 B 输出 AFTER 且未确认基线
- **THEN** BOTH 构建与关联测试两端 SHALL 实际观察 AFTER；SOURCE_ONLY 与显式历史 A 仍观察 BEFORE，不仅断言数据库 ID

#### Scenario: 覆盖率或报告缺失
- **WHEN** 任一整体/受影响指标不达 90%、单元失败、JaCoCo 实际采集或报告缺失
- **THEN** SHALL 保持质量任务未完成，不用旧报告、集成测试或缩小统计范围替代

#### Scenario: 独立验收与清理
- **WHEN** 从根目录完整构建 Compose 并一次 up -d --wait 验收
- **THEN** SHALL 检查默认服务健康、业务链、恢复及历史不变，使用本地受控 SSH/执行器夹具，不连接真实环境，并清理本轮临时容器、网络、卷及无用镜像
