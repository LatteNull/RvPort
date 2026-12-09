## ADDED Requirements

### Requirement: 双端配置必须显式配对并独立校验
schema 2.0 SHALL 显式提供 source/target 配置与 configuration_pairs。每个可用配置必须绑定源修订、编译输入、profile、compiler identity 和授权根；缺失端必须声明 availability=missing 与 reason。扫描器 SHALL 拒绝重复、悬空、角色倒置或 profile/target 冲突配置引用，保留所有输入语言与方言，不擅自构造跨端全组合或仅改 target 参数伪造目标配置。

#### Scenario: 两端多配置
- **WHEN** 两端各有两个配置，请求只声明两组比较
- **THEN** 只规划指定两组，每端每配置独立解析路径、response files 和最后生效选项

#### Scenario: 合法缺失与无效输入
- **WHEN** target 明确缺失，或声明 available 却缺少编译输入
- **THEN** 前者生成可审计 unknown/partial，后者在工作启动前返回 invalid_request

## MODIFIED Requirements

### Requirement: 请求必须选择且只选择一种编译输入
本要求的单份输入选择适用于 legacy_migration。cross_architecture SHALL 对每个可用端的每个配置分别执行相同的唯一选择、安全解析与路径边界要求，显式缺失端按双端输入契约审计。

扫描器 SHALL 要求请求在 `compile_commands` 与显式 `translation_units` 之间恰好选择一种输入。所有输入路径 MUST 在读取前解析、规范化并执行项目根边界校验；未显式授权的根外路径 SHALL 被拒绝。

#### Scenario: 使用编译数据库
- **WHEN** 请求只提供有效的 `compile_commands.json`
- **THEN** 加载器读取数据库并产生候选编译记录

#### Scenario: 同时提供两种输入
- **WHEN** 请求同时提供编译数据库和显式翻译单元
- **THEN** 验证器返回 `invalid_request/input_selector_conflict` 且不读取两者

#### Scenario: 路径越界
- **WHEN** 规范化后的编译数据库、源文件或 response file 位于未授权的项目根外
- **THEN** 加载器拒绝读取并返回脱敏的双语路径边界诊断
