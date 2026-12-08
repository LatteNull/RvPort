# cross-architecture-numerical-comparison Specification

## Purpose

定义 x86 与 RISC-V 对应计算的实现选择、配对、数值语义与精度比较契约，以及 KBscanner 职责边界和后端接入要求。

## Requirements

### Requirement: 双端比较必须围绕对应计算且明确工具职责
cross_architecture SHALL 比较 source 与 target 对应计算的数值语义，覆盖通用实现及架构分别实现。纯 intrinsic 可用性、架构专用类型与目标实现缺失 SHALL 产生职责交接或证据缺口审计；只有具体数值差异机制可以形成数值风险 Finding。intrinsic 的解析身份可作为运算语义证据。

#### Scenario: 受保护的架构实现
- **WHEN** x86 分支调用 AVX，RISC-V 配置选中对应 RVV 或通用实现
- **THEN** 保留 x86 运算作为比较基准，按照两端数值语义判断，不因 AVX 存在单独发布 API 精度风险

#### Scenario: 只有源端实现
- **WHEN** 目标实现未提供或不能证明选中
- **THEN** 记录 target implementation missing/unknown、KB 职责交接和未比较分母，不判定目标已发生精度损失

### Requirement: 实现选择必须绑定真实配置和使用点
扫描器 SHALL 分别验证两端编译器、目标、ABI、扩展、宏、include、构建使用点及源码修订，记录 selected/excluded/unknown 和证明来源。运行时分派 SHALL 保留有界路径集合与谓词。KB 选择证据只在版本、身份、完整性均匹配时复用，报告缺失不阻止本工具自身可靠选择分析。

#### Scenario: 同文件不同使用点
- **WHEN** 一份源码在两个 target 使用点具有不同宏和 include 配置
- **THEN** 分别保留选择结论，某使用点 excluded 不排除另一个活动或未知使用点

#### Scenario: 未知运行时特性
- **WHEN** wrapper 按未固定的硬件特性或输入条件分派
- **THEN** 只比较有依据的条件化路径，未闭合集合计入 unknown，不能选择任意一条作为完整行为

#### Scenario: 外部证明过期或冲突
- **WHEN** KB 分支证据与当前源摘要、配置或 Clang 选择结果不一致
- **THEN** 拒绝复用该证明，产生局部缺口并保留其他独立可证明结果

### Requirement: 计算配对必须可审计且保持未匹配分母
扫描器 SHALL 根据校验后的显式 mapping、同一源码实体或已证明的接口/调用/分派关系建立计算对，记录 verified/assumed 基础及端点引用。显式 mapping 只声明比较意图。名称相似、同行或近邻不得单独证明对应；多对一必须有共同计算边界、输入和输出契约。两端未配对、歧义及新增候选 SHALL 保留。

#### Scenario: 同名函数语义契约不同
- **WHEN** 两端同名函数的参数、输出或调用关系不足以证明对应
- **THEN** 保留 ambiguous/unpaired，不能强配后报告等价或精度下降

#### Scenario: 向量与标量归约配对
- **WHEN** 统一接口与输入长度、参数和输出关系证明向量实现对应标量循环
- **THEN** 建立一个有依据的计算边界，比较归约内部语义并保留各自候选，其他独立循环不被合入

#### Scenario: 目标新增候选
- **WHEN** target 中存在没有 source 对应项的计算
- **THEN** 记录 target-only 候选和配对缺口，不从分母消失

### Requirement: 数值差异结论必须具有双端依据和限定范围
比较 SHALL 覆盖运算/累加精度、融合与舍入点、归约顺序和补偿、转换、近似操作、fenv、特殊值及运行库契约。已证明语义差异、可能数值偏差、精度下降、范围内未发现差异与证据不足 SHALL 分别表达。相同源码、相同 flag 或通用实现标签不构成等价证明。

#### Scenario: 通用实现不同环境
- **WHEN** 两端同一源码采用不同累加类型或实际融合策略
- **THEN** 报告对应计算和有证据的差异机制，保留输入域及量化限制

#### Scenario: 两端共享同一代码缺陷
- **WHEN** 两端存在同一 NaN 比较缺陷且未发现相关跨端数值差异
- **THEN** 该缺陷可作为局部事实，不能据此生成迁移差异 Finding

#### Scenario: lowering 不完整
- **WHEN** source 有 build-faithful IR，target 只有 AST
- **THEN** 仅使用 AST 可证明的相关语义，target 实际 lowering 未知，不借用 source IR 提升置信度

### Requirement: 精度下降必须由参考和误差合同支持
`numerical-accuracy-regression` SHALL 要求固定输入域/前置条件、参考方法与精度、absolute/relative/ULP 指标、零及特殊值策略、阈值和退化判据。扫描器 SHALL 校验离线验证证据的两端源码/配置/二进制、输入、环境和参考摘要，复算指标与判定。无法复核的证据不得升级为已证明结论。缺少合同保持 unknown，不猜测业务容差。

#### Scenario: 目标结果更准确
- **WHEN** 两端结果不同但 target 相对可信参考误差更小
- **THEN** 不判为目标精度下降，保留已观察的数值差异及改善依据

#### Scenario: 两端都超出容差
- **WHEN** 两端误差相同且均超出合同阈值
- **THEN** 分别记录容差失败与比较结果，不将共同错误标成目标退化

#### Scenario: 样本发现退化
- **WHEN** 可验证的同输入样本证明目标误差相对参考恶化超过允许退化量
- **THEN** 发布仅限该样本域的 observed 精度下降，附双方误差与参考，不宣称全输入域结论

#### Scenario: 缺少参考或证据篡改
- **WHEN** 仅有 x86 输出或附件身份/指标校验失败
- **THEN** 不将 x86 默认当真值，缺失为 unknown，篡改证据按协议拒绝并保留其他独立结果

### Requirement: 工具验收与后端双端接入必须分别追踪
工具交付 SHALL 提供双端完整、缺失、部分失败、重试身份及旧版本请求合同夹具与后端交接说明。后端接入 SHALL 在独立 OpenSpec 根跟踪能力协商、两端制品就绪、不可变请求快照、取消重试、存储及报告消费。工具 CLI 验收不能替代产品入口的双端验收。

#### Scenario: 后端仍发送单端请求
- **WHEN** 工具已支持双端但后端继续发送 schema 1.4
- **THEN** 输出明确 legacy_migration，交付记录产品双端接入尚待完成，不能声称前端重扫已经使用新模型
