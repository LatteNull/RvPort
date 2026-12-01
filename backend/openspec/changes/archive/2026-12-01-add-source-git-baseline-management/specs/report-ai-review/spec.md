## MODIFIED Requirements

### Requirement: AI 必须使用触发者个人配置并完整成功
后端 SHALL 使用 REPORT_AI_REVIEW 个人阶段绑定，复用既有持久身份/租约/恢复机制；AI 结论用于初始化未获人工处置的草稿条目，人工决定优先，最终确认须手动提交。配置资格和 Worker 执行能力 SHALL 独立表达，不以历史测试结果代替当前配置。Agent SHALL 通过固定文件索引及按需分段读取逐项复核，原始证据总大小 MUST NOT 直接等同模型单次上下文预算。

#### Scenario: 配置与模式
- **WHEN** 当前触发者无有效个人绑定
- **THEN** SHALL 默认建议 STANDARD，禁止 AI 创建但不阻止普通报告；有绑定且来源有效、没有已知必要执行能力或资源阻塞时建议 AI_ENHANCED，读取不调用模型。

#### Scenario: 当前配置与历史测试分离
- **WHEN** 页面查询当前用户的报告 AI 配置状态
- **THEN** SHALL 根据 REPORT_AI_REVIEW 的个人绑定、profile/runtime 启用状态和必填配置判定 aiConfigurationReady，不要求 probe 成功，不调用模型；配置成功不承诺实际运行成功。
- **AND** SHALL 可复用 GET /api/me/model-stage-assignments 展示当前绑定摘要，不用旧测试成功状态代替当前配置状态；报告 aiBlockers 通过 CONFIGURATION/EXECUTION 分类区分配置与执行阻塞，canGenerateAi 同时考虑来源资格及实际必要的执行能力和已知资源限制。

#### Scenario: 完整输出
- **WHEN** N 个实际 AI 输入执行结束
- **THEN** SHALL 恰有 N 个有效唯一结果，校验枚举、双语依据、证据归属和范围；漏项、重复、未知 ID、非法结构/位置、非零退出或超时均不能发布成功增强报告。

#### Scenario: 依据不足与失败
- **WHEN** 输出合法 INSUFFICIENT_EVIDENCE 或执行发生技术失败
- **THEN** SHALL 分别记录合法建议与任务失败，不能用依据不足掩盖漏项/技术失败，不自动切换普通模式。

#### Scenario: 没有实际 AI 输入
- **WHEN** AI 模式全部跳过或零问题
- **THEN** SHALL 校验个人配置但不调用模型，记录 NOT_REQUIRED 和原因；执行能力以 executionRequired=false 表达，缺沙箱不单独阻塞，不能伪造已复核结果。

#### Scenario: 重试恢复
- **WHEN** 可重试执行故障自动恢复或另一用户手动重新生成
- **THEN** SHALL 前者保持原主体与固定引用，后者建立新执行使用新操作者；每次领取校验账号、项目及配置归属，确定性输入/配额错误不自动重试。

#### Scenario: 多批复核与恢复
- **WHEN** 候选超过单批条数或摘要索引页预算，或者单条证据需要多次读取
- **THEN** SHALL 固定全部 AI 输入 ID、批次、证据/源码摘要、协议版本及配置快照，原文通过独立引用分段读取；不得只因单项原始证据超过256KiB或累计超过16MiB而拒绝。
- **AND** SHALL 逐批持久化已验证结果，恢复复用同计划同配置批次，全部应复核 ID 恰好覆盖且制品完整才发布成功。

#### Scenario: 超限与无效输出
- **WHEN** 真实物化空间、条数、输出或累计执行预算超限，或批次漏项、重复/未知 ID、非法证据
- **THEN** SHALL 返回明确失败类型、适用的实际用量/限制/单位、阶段及已验证进度，不截断候选、自动排除未复核项或发布不完整增强报告；配置/协议/计划改变不得混用旧批次。
- **AND** 证据分页尚未读完 MUST NOT 被描述为原始证据不存在，技术失败不能伪装为 INSUFFICIENT_EVIDENCE。

#### Scenario: 默认处置与人工优先
- **WHEN** 合法逐项复核完成
- **THEN** SHALL 将 CONFIRMED_ISSUE 默认映射 TO_FIX，将 SUSPECTED_FALSE_POSITIVE/INSUFFICIENT_EVIDENCE 默认映射 PENDING_REVIEW；可靠继承的人工决定优先，最终清单须用户手动提交，尚有待复核时拒绝提交。

#### Scenario: 已知沙箱不可用
- **WHEN** 有实际 AI 输入，个人配置满足，但所有有资格 Worker 的当前观测均明确不支持所需沙箱
- **THEN** SHALL readiness 返回 canGenerateAi=false、双语执行 aiBlockers 与 Worker 环境恢复动作；创建时复查并返回 409 REPORT_AI_SANDBOX_UNAVAILABLE，无任务副作用，STANDARD 与历史读取不受影响。

#### Scenario: 未知能力与执行时变化
- **WHEN** Worker 无在线观测、过期或能力混合，或创建后能力改变
- **THEN** SHALL 未知时返回 warning 而不假装已验证或禁止正常排队；执行时仍验证真实隔离能力，失败明确终止，不绕过沙箱、不自动转普通模式。

## ADDED Requirements

### Requirement: Agent 复核文件必须按需可读且保留完整证据
后端 SHALL 提供有版本的批次索引、完整条目证据引用、一次存储的公共分析信息及固定源码分段读取能力。分页/拆分 MUST 保留原路径、顺序、长度和hash，原报告快照不改写；不改变依赖筛选范围、不扩展为全源码主动审计。

#### Scenario: 单项大证据和公共信息
- **WHEN** 一个条目包含超长证据或多个条目引用同一次分析运行
- **THEN** SHALL 将正文分为可无损重组的有界块，公共事实保存一次并按run及内容身份引用，不在每条重复展开；coverage/assumptions/missingEvidence/limitations仍可读取。

#### Scenario: 读取边界与安全
- **WHEN** Agent 请求证据下一页或源码行区间
- **THEN** SHALL 在单次返回字节预算内提供内容、后续游标和完整性信息，拒绝跨任务/条目引用、任意路径和不匹配hash；提示词引导先索引后按需读取，不一次输出全部文件。

#### Scenario: 大数据资源准备
- **WHEN** 后端准备多批复核的固定输入
- **THEN** SHALL 流式物化并增量计量，避免重复序列化大manifest、整文件无界读入内存及逐批复制全部源码；重用的输入只读且不能被输出写入污染。

### Requirement: 复核计划与检查点必须绑定文件协议和资源身份
计划 SHALL 固定候选ID、批次顺序、引用内容、源码及配置摘要、协议/读取器版本和资源策略；资源使用及累计执行预算 SHALL 跨attempt连续计量，MUST NOT 因重试归零。

#### Scenario: 已验证批次恢复
- **WHEN** 临时执行故障后重试且固定身份未变
- **THEN** SHALL 先读取检查点，重新验证已存结果的ID和证据引用，仅执行未完成批次；重建丢失文件只能使用原固定制品。

#### Scenario: Worker 失联后的持久恢复
- **WHEN** REPORT_GENERATE 正在执行且 Worker 被确认失联，任务尚未取消且重试预算未耗尽
- **THEN** SHALL 先围栏旧 attempt，再将同一任务转为持久 PENDING，由既有投递修复器恢复；保留操作者、固定输入、批次检查点和累计预算，投递失败不得丢失恢复事实，重复消息不得重置重试次数。预算耗尽时 SHALL 进入明确失败终态，不扩展其他任务的自动恢复规则。

#### Scenario: 协议升级或配置改变
- **WHEN** v1检查点遇到v2计划，或配置/资源策略/内容摘要已变
- **THEN** SHALL 隔离旧检查点，不拼接为完成结果；旧在途任务仅可在原固定输入可用时构造明确的新计划，保留历史审计和触发者，不取latest源码替代。

### Requirement: Agent 大数据量复核必须通过本地验收
后端 SHALL 在独立Docker资源对超过旧限额的合法证据完成文件协议、分批和检查点回归，并对真实资源超限验证明确终态。相关自有实现及读取器 SHALL 纳入整体和受影响模块至少90%行/分支单元覆盖率。

#### Scenario: 超过旧阈值仍可完整复核
- **WHEN** 合法单条证据超过256KiB且全任务原始证据超过16MiB，实际资源在新配额内
- **THEN** SHALL 可通过分块/分批完成全部预期ID，保留证据摘要与缺口，不以假数据量或早退代替大数据执行。

#### Scenario: 真实超限和语义保护
- **WHEN** 隔离夹具触发真实空间/条数/输出/时间配额或固定输入非法
- **THEN** SHALL 记录可核对的诊断并禁止确定性失败自动重试，不发布残缺增强报告；STANDARD、STALE和当前修复清单判定不被放宽。
