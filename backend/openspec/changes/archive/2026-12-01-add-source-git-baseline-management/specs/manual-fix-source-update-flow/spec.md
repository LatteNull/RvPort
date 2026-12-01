## MODIFIED Requirements

### Requirement: 源码更新后创建新源码版本
系统 SHALL 在源码包上传、Git 同步或受控修复保存成功产生不同提交时创建不可变 `source_revisions`，后续提交不自动更新项目 active 基线。

#### Scenario: 上传线下修复后的源码包
- **WHEN** 用户在已有工作区上传合法修复包
- **THEN** 省略 activate 或为 false 的请求 SHALL 发布候选版本；`activate=true` SHALL 明确拒绝且不产生导入副作用
- **AND** 系统 MUST 保留当前 active 基线，提示需要确认最新提交

#### Scenario: Git 更新线下修复后的代码
- **WHEN** 用户执行 Git 同步且接受新的快进提交
- **THEN** 系统 MUST 创建新源码版本并返回摘要，基线保持不变
- **AND** 相同提交 SHALL 返回无变化，分叉 SHALL 拒绝且保留本地修复

### Requirement: 人工修复后不再要求独立源码对比节点
人工修复流程 SHALL 在源码提交后引导用户确认最新基线，再执行分析和评估报告；问题差异由报告比较提供，代码 diff 由 AI 修复代码框消费独立查询接口，源码管理不承担 diff 展示。

#### Scenario: 源码更新后进入报告驱动流程
- **WHEN** 用户上传线下修复、Git 更新或保存人工修改并发布新提交
- **THEN** 系统 SHALL 创建不可变候选版本并提示确认基线，确认前阻止四类扫描及新建报告
- **AND** 确认时 SHALL 可选择仅设置、KB 后普通报告或 KB 后 AI 增强报告
- **AND** 主流程 MUST NOT 要求进入独立源码对比节点才能继续

#### Scenario: 查看历史差异
- **WHEN** 用户需要确认修复相对历史版本解决了哪些问题
- **THEN** 用户 SHALL 可通过报告比较 API 获取历史差异摘要和差异项
- **AND** 代码差异 SHALL 通过明确提交对查询，不能将报告问题比较冒充代码 diff

#### Scenario: 保留源码比较兼容入口
- **WHEN** 旧前端或既有调用方调用源码 latest compare 或 recheck API
- **THEN** 后端 MAY 继续提供兼容响应，但 SHALL 只遵守确认基线及原有权限、有效性规则
- **AND** 该兼容入口 SHALL NOT 作为人工修复主流程推荐入口或候选自动激活入口

### Requirement: 人工修复入口必须消费当前有效确认清单
后端 SHALL 返回绑定当前源码和报告的确认状态、待修复数、确认 ID、源码摘要、更新入口与待确认基线事实；新增受控人工保存后端能力，通用保存不伪造清单问题已修复。此要求约束人工修复清单入口，MUST NOT 为现有 AI 迁移新增确认清单前置；AI 迁移沿用 migration-report-loop 的全部可投影报告条目规则。

#### Scenario: 未确认或草稿更改
- **WHEN** 当前清单不可用
- **THEN** 人工清单入口 SHALL 返回需要确认的原因，不从旧迁移输入推断修复范围；AI 迁移独立按有效报告/源码资格判定

#### Scenario: 确认空清单
- **WHEN** 当前确认 TO_FIX 为零
- **THEN** SHALL 表示无需本次清单修复并保留确认记录；不阻止通用源码上传或受控人工保存，不伪造验证通过

#### Scenario: 更新源码
- **WHEN** 修复提交已发布但尚未确认新基线
- **THEN** SHALL 保留原基线、报告及固定清单，明确其未覆盖新 head；保存行为不自动标记问题解决
- **AND** 用户确认新基线后 SHALL 将旧报告、草稿和清单保留为历史只读，新版本重新生成并确认，不复制旧清单为当前事实

### Requirement: 代码比较页后端版本选择兼容契约
系统 SHALL 保留 latest compare API 的既有比较状态读取契约；该兼容入口与新增明确提交对的 Git diff 查询分离，不能使候选提交自动成为 active 源码。

#### Scenario: 源码更新后恢复代码比较状态
- **WHEN** 源码导入或修复发布候选版本
- **THEN** latest compare API MUST 继续基于已确认版本返回 current/previous 和比较状态，不能把未确认候选冒充 current
- **AND** 响应 SHALL 允许既有页面恢复状态，新增基线确认后再按既有比较语义更新

#### Scenario: 刷新代码比较页
- **WHEN** 用户刷新或重新进入既有代码比较页
- **THEN** latest compare API MUST 能恢复当前项目最近比较状态，不依赖浏览器临时选择
