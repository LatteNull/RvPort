## MODIFIED Requirements

### Requirement: 候选与 AI 输入必须分别固定并保留风险语义
后端 SHALL 创建时固定源码指纹、四类分析运行及实际选中的第五类迁移结果身份/版本、逐项原始证据和输入策略版本；KB 低风险但未被明确排除的候选、内存序待核实候选 SHALL 可进入，正常依赖和 DISCHARGED 证据不伪造问题。迁移结果的适用关系与投影版本遵守 migration-report-loop，不额外生成 AI 复核缺陷项。

#### Scenario: 任务排队期间新扫描发布
- **WHEN** 当前分析输入改变
- **THEN** SHALL 使用原 manifest，不能 worker 执行时重新读取 latest；发布时重新判断当前有效性。

#### Scenario: 人工排除继承
- **WHEN** 旧人工排除可在同版本可靠匹配且证据位置未实质变化
- **THEN** SHALL 保留来源快照与排除审计但从本次 AI 输入跳过；发生实质变化则重新提交 AI 并按本次结论初始化。

#### Scenario: 内存序候选被建议保留
- **WHEN** AI 或用户建议处理 SOURCE_CANDIDATE/INCONCLUSIVE
- **THEN** SHALL 保留原类别，不能升级 FINDING 或计入已证明正式风险。

#### Scenario: 来源重复
- **WHEN** 多个来源看似描述同一问题
- **THEN** SHALL 第一版仅分组展示并保留逐来源身份、证据、处置与计数，不按标题近似丢弃记录。

#### Scenario: 源码候选和大量发现
- **WHEN** 工具提供真实低置信候选、多个 occurrence 或大量发现
- **THEN** SHALL 保留原始身份、全部位置和证据；不因缺少构建、BC 或数量多而静默丢弃，不扩展既有依赖中以上或未知且未解决的筛选范围。

#### Scenario: AI 判断与原始证据独立
- **WHEN** AI 确认源码候选存在问题
- **THEN** SHALL 保留原始 evidenceLevel、解析假设、coverage、missingEvidence 和正式风险计数，不将其改写为已编译、已运行验证或完整分析；仅对选定条目复核，不扩展全源码主动审计。
#### Scenario: KB 自动候选与原始快照分离
- **WHEN** KB 来源有明确 inactive、纯提示和不确定项
- **THEN** SHALL 按 kb-candidate-v1 自动只将候选纳入评估/AI，原始来源快照保留全部事实；不得要求 KB 人工先判定。

#### Scenario: 旧人工决定不能复活新的确定排除
- **WHEN** 同版本新扫描已证明某扫描项不适用，而旧报告曾手动 TO_FIX
- **THEN** SHALL 不将该项重新注入新候选，保留旧人工审计；仍合格候选的可靠人工决定继承优先，独立 MANUAL 条目沿用原有片段校验。

#### Scenario: AI 不确定不是已确认误报
- **WHEN** AI 返回 SUSPECTED_FALSE_POSITIVE 或 INSUFFICIENT_EVIDENCE
- **THEN** SHALL 在无有效继承决定时初始化 PENDING_REVIEW，不自动视为 scanner 已证明排除；CONFIRMED_ISSUE 初始化 TO_FIX，最终清单仍手动提交。
