## ADDED Requirements

### Requirement: 分支证明输出必须与结论和兼容投影一致
Projector SHALL 在既有 V2 fact/conclusion/occurrences/evidenceChain 中保留真实定义、条件、配置适用性、引用锚点及断点，并保持默认 V2、显式 V1、固定产物名称和已有筛选语义。不得将可能继续路径伪装为无条件配置成功，不得伪造缺失的构建链。新增用户可见说明 SHALL 同时提供中文与英文并保留稳定原因码；若需附加结构信息只能使用现有可选扩展机制。

#### Scenario: 完整局部排除结果
- **WHEN** 纯源码局部证明使当前引用 inactive
- **THEN** evidenceChain SHALL 展示定义到互斥条件及引用的连通链，conclusion SHALL 同步为 inactive 且不可操作、非阻断
- **AND** 无构建输入时不得添加虚构 target/source membership 节点

#### Scenario: 保留具体缺口
- **WHEN** 宏来源、include、配置覆盖、可能终止或预算使证明不完整
- **THEN** SHALL 在适用 reasonCodes/breaks/diagnostics 中给出可定位原因和影响，避免只返回不能解释的笼统缺输入
- **AND** 未知原因码 SHALL 沿用兼容回退而不导致消费者解析失败

#### Scenario: 多格式和知识出处一致
- **WHEN** 同一输入分别生成默认 V2、显式 V1、HTML 和日志
- **THEN** SHALL 保持支持字段的语义一致、原始知识出处及位置可追溯，不改写 Clang/GCC 生成数据来匹配预期数量
- **AND** 相同输入和版本重跑 SHALL 产生确定性身份及排序，整体统计与既有筛选语义一致

#### Scenario: 架构约束证明可追溯且不伪造编译器事实
- **WHEN** VECTORCALC_TARGET_AVX2 间接守卫因必要 x86 条件与目标 riscv64 冲突而排除
- **THEN** SHALL 在现有证据图或可选扩展中保留目标输入来源、版本化架构识别规则、条件定义、使用点及冲突关系
- **AND** SHALL 提供中英文静态约束说明，MUST NOT 生成虚构的编译器宏定义节点或声称 RVV 特性、真实构建已验证

### Requirement: 已知头范围约定与未知副作用必须可区分
Projector SHALL 在既有可选扩展、诊断及证据关联中表达已知头策略版本、头名与包含位置、项目覆盖判断、所采用的项目宏输入范围，以及未知头对证明的具体影响。新增说明 SHALL 为中英双语，保持 V2/V1/HTML/log 对应语义和现有产物合同。范围约定 MUST NOT 冒充完整 SDK 解析、编译器特性证明或真实构建结果。

#### Scenario: 已知头支持范围内静态排除
- **WHEN** 使用已知头策略和已提供项目宏来源证明引用 inactive
- **THEN** SHALL 保留具体策略及范围说明，不仅因头内部未展开将该引用退回 partial；compiled/testsExecuted MUST NOT 因此为 true

#### Scenario: 未知第三方头阻止排除
- **WHEN** 缺失第三方头导致相关宏来源未知
- **THEN** SHALL 输出头名、文件、行号、原因码并关联受影响证明，不能只留下无定位的聚合 missing_input

#### Scenario: 历史制品和未知扩展
- **WHEN** 读取旧制品或消费者不识别新增可选范围字段
- **THEN** SHALL 保持旧结构可读及既有回退，新扫描记录新策略，MUST NOT 回写旧结论

### Requirement: 原始记录和业务候选计数必须分离

Projector SHALL 保留完整原始 findings，采用 kb-candidate-v1 输出互斥 raw/candidates/excluded/hints 及候选子集 uncertain/blocking；raw SHALL 等于 candidates+excluded+hints。summary.findings SHALL 保持 raw，issues SHALL 为 candidates，hints SHALL 为纯提示，inactiveOrGuarded SHALL 为 excluded。V2 SHALL 使用现有 summary.extensions 下 org.rvport.kb-scanner.candidate-selection 表达 policyVersion 和上述计数，不新增主格式或 CLI 参数。显式 V1 SHALL 保持字段结构并提供一致的对应语义，文档 MUST NOT 再声称 issues+hints 等于全部原始数。

#### Scenario: 26 条混合样例
- **WHEN** 固定消费合同夹具的原始记录包含 4 个确定 inactive、17 partial、4 unknown 和 1 complete/info 纯提示
- **THEN** SHALL 输出 raw=26、candidates=21、excluded=4、hints=1、uncertain=21、blocking=0，同时保留全部原始事实与位置
- **AND** 该夹具 MUST NOT 限定新分析器重扫真实源码的候选数，新扫描 SHALL 按实际约束证明重新分类计数

#### Scenario: HTML 默认问题区域
- **WHEN** 输出包含确定排除、提示和候选
- **THEN** 默认问题区域 SHALL 仅列候选，排除/提示可单独追溯；不确定项 SHALL 不称为已确认缺陷，新增用户说明 SHALL 同时提供中英文

#### Scenario: 全部排除及空输入
- **WHEN** 所有原始事实均为确定排除/提示，或原始集合为空
- **THEN** SHALL 输出零候选及正确互斥计数，不伪造扫描未执行，也不暗示真实构建测试通过

#### Scenario: 规模与历史事实
- **WHEN** 对至少 800 引用生成新输出
- **THEN** SHALL 逐项满足分类与计数守恒，不截断原始事实；既有已发布制品 SHALL 不被回写，新工具与后端消费者合同夹具 SHALL 一致
