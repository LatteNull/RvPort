## ADDED Requirements

### Requirement: 新模式必须锁定数值比较规则与依赖
cross_architecture SHALL 默认启用 long-double-abi、x87-excess-precision、fma-contraction、unsafe-fp-optimization、floating-environment、mixed-precision-conversion、fragile-fp-comparison、reduction-reassociation、math-library-variance 和 numerical-accuracy-regression。registry SHALL 按模式声明双方依赖、比较 scope、证据能力、预算与版本；新模式 MUST 拒绝 architecture-specific-fp-api。九条既有数值规则 SHALL 按计算对相关差异判断，accuracy 规则另需参考和误差合同。

#### Scenario: 新模式默认集合
- **WHEN** schema 2.0 未显式配置 rules
- **THEN** 使用固定比较集合并回显 registry/mode，纯 intrinsic 兼容性不生成精度 Finding

#### Scenario: 精度规则缺少合同
- **WHEN** 计算对可比较但未提供 accuracy contract
- **THEN** accuracy assessment 独立 unknown，其他有依据的数值差异规则继续完成

#### Scenario: 输入域和候选隔离
- **WHEN** 计算对 A 存在明确差异，B 证据缺失或与 A 无关
- **THEN** A 的结论和 refs 保持独立，B 不借用 A 的目标 IR、环境或输入域

## MODIFIED Requirements

### Requirement: 覆盖迁移相关浮点风险类别
本要求的十规则集合及单端 API 行为适用于 legacy_migration。cross_architecture SHALL 使用双端数值比较规则集合，保留本要求的独立候选与证据隔离原则，并按计算对评估数值差异；纯架构 API 可移植性由 KBscanner 职责契约承接。

扫描器 SHALL 使用稳定 finding code 和独立 rule version 检测并分类十类 x86→RISC-V 浮点迁移风险：`long-double-abi`、`x87-excess-precision`、`fma-contraction`、`unsafe-fp-optimization`、`floating-environment`、`mixed-precision-conversion`、`fragile-fp-comparison`、`reduction-reassociation`、`math-library-variance` 和 `architecture-specific-fp-api`。registry MUST 明确每条规则的 source/IR fact kinds、profile/build-context 字段、IR capability、assessment scope、evidence mode、默认启用状态、预算键和确定性排序；请求未注册 code 或不受支持 rule version MUST 返回 `rules_not_available`，不得被静默接受或产生占位结论。

#### Scenario: 使用默认完整规则集合
- **WHEN** schema 1.3 请求省略规则选择
- **THEN** 扫描器按 registry 稳定顺序启用十条规则，并在结果 metadata 中记录 code、rule version、dependency 摘要和 registry digest

#### Scenario: 旧版本请求保持既有默认规则
- **WHEN** 受支持的 schema 1.0-1.2 请求省略规则选择
- **THEN** 扫描器按该协议版本锁定的四条核心规则解释请求，不因工具升级静默增加 findings

#### Scenario: 选择规则子集
- **WHEN** 请求只选择 `mixed-precision-conversion` 和 `fragile-fp-comparison`
- **THEN** 扫描器只规划这两条规则的 assessment，其他规则为未请求且不影响整体状态

#### Scenario: 请求未知或不兼容规则
- **WHEN** 请求启用未注册 code 或指定不受支持的 rule major version
- **THEN** 扫描器在事实提取前返回 `invalid_request/rules_not_available`，并列出当前支持的稳定 code/version

### Requirement: architecture-specific API 必须绑定声明身份和目标保护
本要求的十规则集合及单端 API 行为适用于 legacy_migration。cross_architecture SHALL 使用双端数值比较规则集合，保留本要求的独立候选与证据隔离原则，并按计算对评估数值差异；纯架构 API 可移植性由 KBscanner 职责契约承接。

`architecture-specific-fp-api` SHALL 根据解析后的 declaration/builtin/intrinsic identity、头文件、required target features、模板/宏 provenance 和有效条件编译分支识别 x86 SIMD intrinsic、专用向量数学入口及其他架构限定浮点 API。字符串名称相似不得单独命中；已验证只在 x86 分支编译且目标有独立实现的可移植 wrapper MUST NOT 作为无保护调用报告。finding SHALL 给出 RISC-V 替代调查和语义对比清单，但不得自动声明某替代完全等价。

#### Scenario: 无保护使用 x86 intrinsic
- **WHEN** C/C++ 表达式解析到 x86-only floating-point intrinsic，当前编译路径可达且 target profile 不支持所需 feature
- **THEN** 扫描器发布 deterministic finding，引用 declaration、header、feature、guard 和 source/target profiles

#### Scenario: 可移植 wrapper 具有目标分支
- **WHEN** wrapper 的 x86 intrinsic 位于验证过的 x86 分支，RISC-V 分支解析到独立受支持实现，且对外调用不泄露架构类型
- **THEN** x86 分支自身不产生无保护 API finding，相关语义等价性仍可作为人工验证建议

#### Scenario: 宏分支 provenance 不完整
- **WHEN** intrinsic 位于宏/条件编译中但 active guard 或 expansion provenance 无法确定
- **THEN** assessment 为 `unknown`，不得仅按头文件或函数名称报告确定风险

**证据可信度加固（规则 1.1）**

### Requirement: 十条规则必须以独立语义问题为评估边界
本要求的十规则集合及单端 API 行为适用于 legacy_migration。cross_architecture SHALL 使用双端数值比较规则集合，保留本要求的独立候选与证据隔离原则，并按计算对评估数值差异；纯架构 API 可移植性由 KBscanner 职责契约承接。

扫描器 SHALL 为全部十条规则构造独立且稳定的语义候选。FMA 以完整乘加/乘减候选为单位，x87 以有证据连接的求值链至存储/舍入边界为单位，浮点环境以函数内可证明的状态影响区间为单位，比较和精度转换以表达式为单位，数学库与架构 API 以实际调用点为单位，ABI 以独立声明边界为单位，归约以独立循环与递推累加器为单位，危险优化以有效配置风险成员为单位。不同调用、表达式、循环、状态区间或函数 MUST NOT 因同规则、同名、同行、同文件或同 TU 合并；同一语义候选的多个直接事实 SHALL 去重并保全。

#### Scenario: 跨函数独立 API 和数学调用
- **WHEN** 两个函数分别包含可确定命中的架构 API 或 libm 调用
- **THEN** 对应规则分别产生两个 assessment 和两个 Finding，各自仅归属自己的调用及必要共享环境信息

#### Scenario: 同函数的独立表达式和归约
- **WHEN** 同函数包含两个独立 FMA 候选、求值链、比较表达式、精度转换或归约递推
- **THEN** 按规则语义分别评估并输出，不能将全部位置包装为同一风险

#### Scenario: 浮点环境状态影响区间
- **WHEN** 不同函数或同一函数内存在可证明独立的环境状态影响区间
- **THEN** 各区间分别判断，另一区间的恢复操作或未知调用不能覆盖当前区间结论

#### Scenario: 同一乘加的多份事实
- **WHEN** 同一 FMA 表达式具有 multiply、add、cast 和关联 lowering 等事实
- **THEN** 这些事实仅形成同一候选的证据，不按节点数重复发布 Finding
