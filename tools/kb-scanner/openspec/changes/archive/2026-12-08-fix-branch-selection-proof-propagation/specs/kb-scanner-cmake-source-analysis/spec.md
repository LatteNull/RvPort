## MODIFIED Requirements

### Requirement: CMake 求值必须有界且遵守目标配置与作用域
Evaluator SHALL 支持字面 set、简单变量/列表展开、list(APPEND)、有界 if/elseif/else、括号、NOT/AND/OR、已知布尔值、STREQUAL、安全 MATCHES 子集和本地 include/add_subdirectory。它 SHALL 区分目录、变量、target、参数顺序及配置；未知 cache/option、生成器表达式、函数/宏、未知命令副作用 SHALL 污染所影响的状态，不能跳过后声称确定。目标 CPU SHALL 来自 ScanContext，其他未知目标信息 MUST NOT 从宿主或 x86 已观察配置推断。Evaluator SHALL 在预算内区分可行路径、继续路径及其变量状态，保留独立于未知开关的已证明条件关系；这些关系 SHALL 保留成立前提，MUST NOT 被解释为无条件配置成功。

#### Scenario: 完整 CPU 条件
- **WHEN** 入口仅按 CMAKE_SYSTEM_PROCESSOR 的受支持条件区分 x86 和 RISC-V
- **THEN** 求值 SHALL 使用目标 CPU 确定对应分支，并保留条件与变量来源
- **AND** MUST NOT 建模 RISC-V 错误选中 x86 的交叉编译误选

#### Scenario: 外部覆盖和动态副作用
- **WHEN** 分支依赖未证明的 option/cache、生成器表达式或未知命令可能修改的变量
- **THEN** 相应分支及依赖选择 SHALL 为 unknown，不得用默认值或旧变量值证明 selected/inactive

#### Scenario: 路径与复杂度边界
- **WHEN** include 指向根外、形成循环，或展开/匹配/命令数超过预算
- **THEN** scanner SHALL 停止相关求值并给出可定位的稳定 reason
- **AND** MUST NOT 读取根外内容、执行命令或无限展开/匹配

#### Scenario: 无关未知开关之后的确定架构关系
- **WHEN** 未知覆盖率开关不改变目标架构变量，且继续路径中的 CPU 判断完整区分 RVV 与 AVX 参数
- **THEN** SHALL 保留继续路径上 RVV 参数适用、AVX 参数不适用的有条件证明，同时保留开关及配置完整性未知
- **AND** 不得把 option 默认 OFF 当作用户实际配置，也不得将独立关系全部抹成无来源 unknown

### Requirement: CMake 显式拒绝必须尊重控制流终止和必需范围
Analyzer SHALL 仅在入口、目标条件、执行顺序及必需范围完整时，为 message(FATAL_ERROR) 生成配置拒绝 proof 和 missing_riscv_selection_path Observation。确定终止路径后的事实 SHALL 保留，但 MUST NOT 生成该路径的后续 selected target/source，也不得作为安全互斥排除证明。未知条件内的可能终止 SHALL 与仍可继续路径分开：后续关系必须带有真实可行前提，无法闭合的路径保持 unknown，不能将“可能拒绝”当作“已拒绝”或“已成功”。最终 blocking SHALL 由 Classifier 决定。

#### Scenario: 根配置先拒绝后声明 AVX 目标
- **WHEN** 必需入口对目标 RISC-V 确定到达 FATAL_ERROR，之后才声明 AVX library
- **THEN** scanner SHALL 证明该入口配置拒绝，并保留后续源码/参数事实
- **AND** MUST NOT 声称后续 library 已在 RISC-V 配置中选中或已安全隔离

#### Scenario: 拒绝条件或入口未知
- **WHEN** fatal 位于未引用片段、可选模块或未知条件内
- **THEN** scanner SHALL 限定其作用范围或保持 unknown，不得将它升级为项目级确定阻断

#### Scenario: 可能拒绝与成功继续路径并存
- **WHEN** 一个未知配置分支可到达 fatal，另一可行分支继续执行独立且完整的架构选择
- **THEN** SHALL 同时保留可能拒绝断点与继续路径关系，不把后者作为整体配置已成功的证据
- **AND** 路径预算耗尽或存在未解析副作用时 SHALL 保守合流并输出明确原因
