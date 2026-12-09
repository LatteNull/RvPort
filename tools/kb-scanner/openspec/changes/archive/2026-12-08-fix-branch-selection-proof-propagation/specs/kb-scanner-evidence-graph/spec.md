## ADDED Requirements

### Requirement: 条件宏定义必须保留到使用点的必要条件关联
Analyzer SHALL 在既有宏会话中保留 define/undef 的路径条件、first-match、祖先守卫、顺序和来源集合，合流 MUST NOT 仅保留 unknown 而丢弃可用关联。多个可行来源 SHALL 析取合并，使用点 SHALL 消费当前实例的完整来源；缺少构建数据库不禁止源码证明，项目宏可按声明的已提供输入范围追踪来源，但缺少记录 MUST NOT 被伪造为显式 undef 或编译器宏事实。

#### Scenario: if elif else 后间接使用宏
- **WHEN** 源码 12–18 行在互斥架构条件中定义项目宏，57 行使用它保护 63–65 行汇编
- **THEN** SHALL 连接定义路径、宏使用点与汇编 occurrence，并保留前面分支未匹配的条件；可用关系不得在 endif 合流后消失

#### Scenario: 外部定义绕开本地架构条件
- **WHEN** 适用配置通过显式 -D 无条件定义项目宏，或另一可行源码路径定义同名宏
- **THEN** SHALL 纳入该来源，不得继续断言项目宏定义必然蕴含本地 x86 条件；-U、undef、重定义 SHALL 按顺序作用

#### Scenario: 架构宏改写或输入不可解析
- **WHEN** 已知输入改写了架构识别宏，或存在无法解析且可能影响该关系的参数、响应文件、强制 include 或相关宏写入
- **THEN** SHALL 使受影响约束保守失效并记录具体缺口，不以目标身份覆盖实际写入，不使用源端编译宏证明目标约束

#### Scenario: include 的相关与无关缺口
- **WHEN** 未解析 include 与候选证明同时存在
- **THEN** SHALL 先按项目搜索优先级及版本化已知头策略分类；未知头可能提供额外项目宏定义或重写相关条件时不得输出完整排除
- **AND** 已知标准/架构头可跳过内部展开并保留项目宏来源，独立必要条件 SHALL 保留；MUST NOT 将任意尖括号头都当已知头

#### Scenario: 多实例及值语义
- **WHEN** 同名宏在多个 TU/target/include 实例取不同来源，或定义为 0 后分别测试 defined 和数值
- **THEN** SHALL 隔离来源与条件并按真实定义性和值解释，不能跨实例借用排除关系

### Requirement: 宏活跃性必须传播至普通引用并形成闭合证明
Analyzer SHALL 在现有宏状态会话和关系图上，将所有相关普通调用、类型、汇编及宏终端的分支活跃性绑定到引用实例；不以宏包装调用或现有 Finding 作为唯一入口。完整证明 SHALL 包含支配定义/取消定义、求值条件、祖先分支和命中锚点；无构建输入时允许闭合纯局部证明，但不得伪造构建起点。

#### Scenario: 无 recipe 且只有直接 intrinsic
- **WHEN** 本地常量定义足以排除直接 intrinsic 所在分支，既无构建绑定也无函数式宏调用
- **THEN** SHALL 运行需要的局部状态分析并提供引用级完整排除 proof

#### Scenario: 跨文件重定义和同名宏
- **WHEN** 本地头在不同 TU/不同调用位置以不同宏状态包含，并出现重新定义或 undef
- **THEN** SHALL 使用当前实例的可见定义与次序，保留冲突或未知来源，不跨实例复用结论

### Requirement: 未知宏副作用必须可定位并允许有证明的后续恢复
Analyzer SHALL 记录未知 include、冲突、未知指令、预算导致的状态失效及位置；未知头没有影响范围证明时继续保守失效，符合已知头策略的头仅记录范围约定。后续支配当前使用点的明确 define/undef SHALL 恢复对应状态；独立于失效宏的闭合条件 SHALL 保持有效。项目宏范围假设不等于显式 undef，目标架构或机器参数不等于编译器预定义宏事实。

#### Scenario: 未知 include 位于定义之后
- **WHEN** 宏先定义后遇到可能改变该宏的未知 include，随后被用于条件
- **THEN** SHALL 保留失效边界，不能沿用旧定义证明 inactive

#### Scenario: 未知 include 之后显式恢复
- **WHEN** 未知 include 之后对 USE_RVV 无条件明确重新定义为 1，至引用前没有新的相关失效
- **THEN** SHALL 使用新的支配定义证明对应 else 不活跃，并保留先前 include 的独立诊断

#### Scenario: 缺少目标特性宏依据
- **WHEN** 只有目标 riscv64 或 -march=rv64gcv，未证明目标编译器的 __riscv_v_intrinsic 定义性
- **THEN** SHALL 保持相关条件未知，不从主机、x86 编译数据库或名称推导其为真

#### Scenario: 未执行分支的副作用
- **WHEN** 一个不可行分支包含未知 include 或 redefine
- **THEN** SHALL 保留原始事实但不把该分支副作用应用到可行兄弟分支状态

### Requirement: 项目头搜索必须使用适用的可信构建目录
宏会话 SHALL 按 TU/target 传播完整且适用的 include 搜索目录，遵守引号当前目录优先和目录顺序；未解析目录、根外目录 MUST NOT 被绕过以猜测标准头，也不得借用其它 target 的目录。已识别标准/架构头仅在项目搜索无命中且无相关阻塞后采用已知头策略。

#### Scenario: CMake 项目头不在源码当前目录
- **WHEN** target 明确引用项目 include 目录，源码以 vectorcalc/vectorcalc.h 包含真实头
- **THEN** SHALL 在该 target 的目录中解析头并保留有序宏作用，不报该项目头不存在
- **AND** 头内已知标准 include SHALL 记录范围约定，未知 include SHALL 单独保留缺口

#### Scenario: 多 target 同名头与边界
- **WHEN** 两个 target 搜索目录不同或目录未知、越界、预算耗尽
- **THEN** SHALL 隔离搜索结果，未知或不安全路径不得产生确定排除证明

### Requirement: 已知头策略必须保留项目覆盖和风险检测
Analyzer SHALL 使用版本化精确标准头清单，并复用现有 x86 头知识识别架构头；先搜索适用项目路径，再在无命中及无相关阻塞时跳过已知头的内部展开。该策略 SHALL 保留项目自有宏来源，不读取宿主系统 SDK，不保证头存在或特性支持。原始 include 事实与架构风险检测 MUST 保留，命中白名单本身 MUST NOT 排除风险。

#### Scenario: 普通标准头不污染项目宏
- **WHEN** cstddef、cstdint 或 stdexcept 未被项目同名头覆盖，且搜索范围无相关缺口
- **THEN** SHALL 跳过内部展开，保留前后项目宏的来源关系，并记录头名、位置与策略版本，不产生全宏未知

#### Scenario: 项目提供同名标准头
- **WHEN** 当前适用搜索路径先找到项目自有 stdint.h 或 immintrin.h
- **THEN** SHALL 解析该文件实际定义及嵌套包含，不能按白名单忽略其中对 VECTORCALC_TARGET_AVX2 的覆盖

#### Scenario: 搜索路径不完整或同名文件不可读
- **WHEN** 较优先目录未知、同名文件不可读、路径越界或 include 解析预算耗尽
- **THEN** SHALL 保留具体缺口，不回退白名单来绕过无法确定的项目覆盖

#### Scenario: 缺失第三方头和动态包含
- **WHEN** vendor_config.h 不存在或 include 操作数无法展开，即使采用尖括号包含
- **THEN** SHALL 保留未知副作用和位置，未明确影响范围时保守失效，后续支配重定义仍可恢复

#### Scenario: 架构头依然接受风险匹配
- **WHEN** immintrin.h 命中已知架构头清单
- **THEN** SHALL 保留 include 风险事实；无完整守卫排除证明时保留候选，只有目标不适用证明完整时才排除
- **AND** MUST NOT 因识别此头推断 __AVX2__、编译器支持或实际编译成功

### Requirement: 项目宏来源必须限定于已提供输入并显式记录范围
Analyzer SHALL 区分具有源码/构建来源的项目自有宏、编译器/库拥有的宏、保留名称及未知归属。对已识别项目宏，在已提供源码和适用构建输入不存在相关缺口时 SHALL 不额外添加假想外部定义路径；有具体缺口时 SHALL 保留未知。该约定 MUST 可追溯，不得伪造显式取消定义或把未知名称普遍置零。

#### Scenario: 无编译数据库的项目宏条件定义
- **WHEN** 源码包含项目宏的完整条件定义，仅经过符合策略的已知头且无相关未知输入，没有编译数据库
- **THEN** SHALL 在声明的源码输入范围内传播必要架构条件，不凭空猜测外部 -D；无须额外添加源码 undef

#### Scenario: 已提供输入存在外部覆盖或缺口
- **WHEN** 适用 -D/-U、源码重定义或强制包含影响项目宏，或相关响应文件/选项无法解析
- **THEN** SHALL 按实际顺序纳入覆盖，无法解析时保留未知；一个配置未知不得被另一配置排除覆盖

#### Scenario: 标准库和编译器宏不能套用项目宏假设
- **WHEN** 条件依赖没有可信定义来源的 INT64_MAX、assert、__AVX2__、__riscv_v_intrinsic 或未知归属名称
- **THEN** SHALL 保留未知，不因标准头白名单、名称未出现定义或目标架构而赋值；显式提供的有效宏输入仍按原有顺序处理
