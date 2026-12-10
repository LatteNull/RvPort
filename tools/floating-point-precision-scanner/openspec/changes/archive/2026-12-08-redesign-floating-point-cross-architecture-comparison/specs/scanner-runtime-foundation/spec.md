## ADDED Requirements

### Requirement: 双端匹配和比较必须共享预算与失败边界
cross_architecture SHALL 对双端配置、候选、分派路径、匹配边、比较 assessment 和输出统一执行稳定排序与惰性预算，共用全局 wall/CPU/RSS 限额。局部失败只影响依赖它的计算对，预算未处理项必须计为 unknown 并保留 frontier。算法 MUST NOT 无界枚举全部候选的笛卡尔积。

#### Scenario: 目标单配置失败
- **WHEN** target 一个配置失败，另一配置对应计算对证据完整
- **THEN** 保留失败配置及相关未比较分母，独立计算对继续，整体按 partial 规则映射退出码

#### Scenario: 高歧义匹配超限
- **WHEN** 候选匹配边达到上限
- **THEN** 停止扩展边，保留稳定前缀及缺口，不能任选首个匹配或报告全部等价

## MODIFIED Requirements

### Requirement: 运行时执行已注册核心规则并保留 facts-only 兼容模式
本要求的十条既有规则与 migration_risks scope 适用于 legacy_migration。cross_architecture SHALL 由模式专属 registry 驱动比较规则，以计算对为 scope，公开双端覆盖分母和 cross_architecture 数值分析范围，保留以下状态、空规则与局部异常语义。

扫描器 SHALL 在 source facts、IR facts、evidence、profiles 和可选 build contexts 通过各自 schema/摘要校验后，按 registry 稳定顺序执行请求启用的十条规则，并将每个 rule/scope 的结果记录为 `matched`、`not_matched`、`unknown`、`skipped` 或 `failed` assessment。descriptor SHALL 驱动所需 source/IR fact kinds、profile/build-context fields、IR capability、assessment scope、evidence mode 和预算；运行时不得为规则硬编码未声明依赖。只有 `matched` SHALL 形成 finding candidate；`unknown`、`skipped` 和 `failed` MUST 进入独立分母和诊断，且不得被统计为安全。有效 suppression 在稳定 candidate 身份生成后应用。空规则集合 SHALL 跳过规则层、保持 `findings=[]` 并明确 `analysis_scope=facts_only`。

#### Scenario: schema 1.3 默认规则全部完成
- **WHEN** schema 1.3 请求省略规则配置，十条默认规则的必需 facts/evidence/profile/build-context 均完整且执行成功
- **THEN** 结果标记 `analysis_scope=migration_risks`，公开十条规则、依赖摘要及逐状态 assessment 分母，并发布或审计抑制所有 matched candidates

#### Scenario: 显式空规则集合
- **WHEN** 请求设置 `rules.enabled=[]`
- **THEN** 扫描器只完成 facts/evidence pipeline，结果标记 `facts_only`，且不把空 findings 描述为无迁移风险

#### Scenario: 规则只依赖 AST
- **WHEN** 启用规则的 descriptor 不要求 IR，且所需 source facts/profile 完整
- **THEN** 该规则可完成 assessment，不因请求未提供共享 BC 而无关地变为 unknown

#### Scenario: 单条规则发生可隔离异常
- **WHEN** 一条规则在某个 scope 内抛出已分类的可隔离异常，而其他规则输入有效
- **THEN** 该 scope assessment 为 `failed`，其他规则继续，整体状态按可用与失败 assessment 保守聚合
