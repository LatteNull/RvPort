## ADDED Requirements

### Requirement: Classifier 必须消费匹配引用的完整分支排除证明
Classifier SHALL 将匹配当前 occurrence、TU 和配置的闭合分支证明用于最终分类。全部适用可行路径排除的引用 SHALL 为 inactive、actionable=false、blocking=false；至少一个活动或未知适用配置 SHALL 阻止无条件排除。无关旁支的缺口 MUST NOT 覆盖已经闭合的局部证明，相关缺口仍须阻止安全降级。项目评估 SHALL 分开反映引用状态、输入完整性和配置可能拒绝，不能把静态排除等同真实构建/测试通过。

#### Scenario: 简单本地常量宏闭合
- **WHEN** 宏分析已证明 USE_RVV=1 对当前 else 引用生效，而构建数据库缺失
- **THEN** SHALL 使用局部证明输出 inactive，而不是继续输出 confirmed-local-x86-dependency-target-unproven

#### Scenario: 多配置存在活动引用
- **WHEN** 同一符号在一配置被排除，在另一配置仍活动或未证明
- **THEN** SHALL 保留适用配置与 occurrence 差异，不因其中一条 inactive 将整体归为无风险

#### Scenario: AI 修复成功但证明不完整
- **WHEN** 输入含 AI 已修复说明或目标实现，但分支证明仍不完整
- **THEN** SHALL 保留 unknown/partial 及缺口，不依据 AI 状态过滤原始发现

#### Scenario: 缺少整体构建验证
- **WHEN** 所有当前命中的 x86 引用均被完整局部证明排除，但目标构建或测试没有执行
- **THEN** SHALL 表达静态排除及其他已知缺口，MUST NOT 声称真实构建或运行验证成功

#### Scenario: 文件选中但具体引用分支未知
- **WHEN** target/source 已选中，该引用的分支证明仍 unknown，且不存在完整的必要架构条件冲突证明
- **THEN** SHALL 保留 partial 和证据缺口，不能仅凭文件成员关系判为 complete/blocking
- **AND** 同一分支中的向量类型、intrinsic、汇编 SHALL 遵守相同规则

#### Scenario: 宏特性值未知但必要架构条件已冲突
- **WHEN** 完整且匹配使用实例的必要条件证明所有适用路径都与目标架构不相容，编译器特性宏值仍未知
- **THEN** SHALL 对 intrinsic、类型和汇编一致输出 inactive/actionable=false/blocking=false 并自动排除候选
- **AND** MUST NOT 因未执行编译器探测撤销该静态约束证明，也不得把它升级为编译、测试或项目迁移完成

### Requirement: 业务候选必须自动排除确定不适用并保留未知

Scanner SHALL 按 kb-candidate-v1 将原始事实互斥分为 EXCLUDED、HINTS、CANDIDATES。合法一致的 inactive/actionable=false/blocking=false SHALL 为 EXCLUDED；非 inactive 的 complete/info/actionable=false/blocking=false 纯提示且无未决或矛盾 SHALL 为 HINTS；其余 SHALL 为 CANDIDATES。相关证据不足、类型非法、字段缺失或矛盾 MUST NOT 被当成确定排除。工具 SHALL 为每个确定排除提供适用 occurrence/TU/target/configuration 的完整证明，不依赖用户在 KB 阶段人工确认。

#### Scenario: 确定排除与真实活动共存
- **WHEN** 某引用全部适用配置已证明不活动，而其他引用活动或未知
- **THEN** 前者 SHALL 自动退出候选，后者 SHALL 保留；不得按名称或 AI 修复完成状态整体排除

#### Scenario: 非阻断不代表无问题
- **WHEN** partial/unknown/ambiguous 或低风险记录 blocking=false，甚至 actionable=false
- **THEN** SHALL 保留为候选并标明缺口，不要求 KB 人工先纳入

#### Scenario: 矛盾或畸形结论
- **WHEN** inactive 与 blocking=true 并存，或关键资格字段缺失/类型非法
- **THEN** SHALL 保留候选和可解释诊断，不让非法类型或空值造成静默漏项

#### Scenario: 已闭合证明不受无关缺口抹除
- **WHEN** 存在无关系统头缺口，但当前引用的排除证明已完整闭合
- **THEN** SHALL 保持确定排除；若缺口实际影响当前证明，则保守保留未知并解释原因
