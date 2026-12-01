# migration-report-loop Specification

## Purpose

TBD - created by archiving change add-migration-report-loop. Update Purpose after archive.

## Requirements

### Requirement: 迁移输入必须取自当前评估报告的全部条目
后端 SHALL 以当前有效报告全部可投影 SCANNER 条目为迁移输入，不按 TO_FIX/非 TO_FIX 过滤，不要求确认清单。条目 id SHALL 使用 originalSnapshot.evidence.scannerFindingId，sourceFindingIds SHALL 携带报告条目ID，定位来自报告固定源码字段。MANUAL 或缺少稳定扫描身份的条目 SHALL 跳过并记录原因，不伪造身份。既有 solver 映射、不可迁移事实过滤和去重继续适用，适配数与最终执行数 SHALL 分别可解释。输入 SHALL 冻结报告版本、投影摘要、源码身份及个人 AI_MIGRATION 配置，MUST NOT 回读 KB latest 替换输入。

#### Scenario: 报告条目全量投影
- **WHEN** 存在当前有效报告并创建迁移
- **THEN** 全部具有 scannerFindingId 的 SCANNER 条目 SHALL 进入投影适配，复核状态不影响适配资格
- **AND** 最终投影ID SHALL 与稳定扫描身份对应，sourceFindingIds 可追溯报告条目，去重/不可迁移项另计原因而非悄悄漏项

#### Scenario: 人工条目跳过
- **WHEN** 报告项为 MANUAL 或缺少 scannerFindingId
- **THEN** SHALL 不生成迁移条目，manifest 记录跳过原因
- **AND** 未参与项保持 NOT_MIGRATED，不伪造迁移结果

### Requirement: 无报告时迁移创建必须被拒绝
创建 SHALL 要求 READY、当前报告持久 contextHash 与真实当前输入一致且存在可执行投影；MUST NOT 仅凭 publishState=CURRENT 判定有效。创建/执行 SHALL 复核报告、源码及投影身份，输入过期不可自动重试；有效会话的重试只能恢复原固定输入。报告为权威输入，遗留 scanRunId MAY 仅用于数据库溯源，MUST NOT 用作独立 KB 成功前置或改读扫描结果。

#### Scenario: 无报告拒绝
- **WHEN** 项目无当前报告
- **THEN** SHALL 返回 AI_MIGRATION_REPORT_REQUIRED 和双语指引，不创建任务

#### Scenario: 报告过期拒绝
- **WHEN** 创建时已 STALE，或执行前报告/投影上下文已变化
- **THEN** SHALL 返回 AI_MIGRATION_REPORT_STALE 并停止，不把当前计算的 contextHash 写回旧报告当作有效依据

#### Scenario: 候选提交待确认
- **WHEN** head 不等于 baseline 或工作区正在编辑/恢复
- **THEN** 新迁移 SHALL 被阻止，历史可读；既有会话只允许按原租约恢复固定输入，不获取新 head 替换源码

### Requirement: 迁移终态必须回写报告条目的迁移状态
后端 SHALL 按冻结的双轨ID及经校验结果维护迁移投影，保留 MIGRATED、MIGRATION_NO_WORK、MIGRATION_PENDING、MIGRATION_FAILED、NOT_MIGRATED 及 migrationRunId。SUCCEEDED 按 DONE/NO_WORK_NEEDED/PENDING 分类；FAILED/CANCELLED 对参与项记录失败。状态 SHALL 绑定结果版本、输入源码及生效发布映射，非实际生效的运行现场回滚不得覆盖项目状态。原 findings、扫描产物、历史报告 manifest 和人工决定 MUST NOT 被改写。更新 SHALL 原子推进 migrationProjectionVersion；失败不阻塞迁移终态，但必须持久化待协调记录并幂等恢复。

#### Scenario: 成功运行回写
- **WHEN** 校验成功且有效发布结果含17条 DONE
- **THEN** 对应报告项 SHALL 记录 MIGRATED 和运行/结果版本；未参与项不被修改
- **AND** 状态不表示已通过构建或自动化测试

#### Scenario: 回滚后状态重算
- **WHEN** 已发布运行 hard 回滚有效落为新的项目提交
- **THEN** SHALL 按生效源码与结果版本重算状态，回到原内容的项为 NOT_MIGRATED，保留运行追溯
- **AND** soft/working-tree 只改变运行视图时不得用其指针覆盖项目生效状态

#### Scenario: 回写失败不阻塞终态
- **WHEN** 投影事务失败或并发冲突
- **THEN** 迁移终态 SHALL 保留，持久协调记录驱动恢复并暴露失败诊断
- **AND** 未协调结果不得充当当前可信来源，晚到旧版本不能覆盖新状态

#### Scenario: 与报告生成竞争
- **WHEN** 迁移回写发生在预览、自动链确认或报告创建之后
- **THEN** SHALL 通过投影版本检测冲突，不能因草稿版本未变而覆盖较新事实

### Requirement: 迁移结果必须作为报告的第五类输入来源
AI_MIGRATION_RESULT SHALL 保留为第五类来源，记录运行摘要、逐项结论及版本化制品，不产生新的扫描缺陷。选择 SHALL 匹配真实 inputSourceRevision/projectBaseCommit 或已发布 resultSourceRevision/projectResultCommit，并纳入 resultVersion、publication 与 migrationProjectionVersion；不能仅通过 KB run 关联或 SUCCEEDED 状态选择。结果基线匹配时 SHALL 标记 RESULT_PROVENANCE、展示原输入和结果身份；其他祖先记录只留历史。基线待确认时不得绕过报告门禁。

同源码同稳定证据且有效迁移状态 SHALL 按既有 MIGRATED/MIGRATION_NO_WORK 风险口径处理；跨源码不复制迁移状态扣减新扫描风险。历史报告 MUST NOT 重算，迁移处置 MUST NOT 被描述为构建验证通过。

#### Scenario: 迁移后报告计数下降
- **WHEN** 同源码同证据的新报告继承17条有效 MIGRATED，且基线门禁及来源资格满足
- **THEN** 相比未迁移状态，formalRiskCount SHALL 减少对应17条，findings 保留全部原始项及迁移状态
- **AND** 确认新源码后不得套用此规则直接扣减新扫描的17条，只能按新证据重新判断

#### Scenario: 无迁移时报告不变
- **WHEN** 项目无有效迁移结果
- **THEN** 四类扫描报告 SHALL 保持原行为，无可用第五来源，风险计数不变

#### Scenario: 新基线追溯结果
- **WHEN** 用户确认了某运行发布的项目结果提交
- **THEN** 报告 MAY 纳入该结果的追溯摘要，明确 RESULT_PROVENANCE，不将其冒充新基线扫描或继承旧 MIGRATED

### Requirement: readiness 必须暴露迁移结果来源与报告前置
报告 readiness SHALL 保留 AI_MIGRATION_RESULT 的 available/runId/candidateCount，并表达输入/结果身份、版本和关系。候选数 SHALL 不把迁移摘要算成扫描发现。迁移 readiness SHALL 依赖有效 REPORT、READY 源码和真实投影资格，MUST NOT 恢复独立 KB 或确认清单硬前置。资格计数、输入冻结和复检 SHALL 使用无展示 manifest 提取的轻量查询。

#### Scenario: 迁移前置展示报告依赖
- **WHEN** 无有效当前报告
- **THEN** SHALL 返回 REPORT 未满足及生成报告指引，KB_SCAN 不作为独立资格项

#### Scenario: 大报告输入查询
- **WHEN** 828条复核项与至少约52.8MB报告参与迁移资格/创建/复检
- **THEN** SHALL 通过轻量计数或专用迁移投影完成，不逐项从大 manifest 读取 displayEvidence，也不调用展示补算器
