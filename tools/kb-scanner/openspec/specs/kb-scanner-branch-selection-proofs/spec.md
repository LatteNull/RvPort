# KB Scanner 分支选择证明规范

## Purpose

定义源码分支、项目宏来源、目标架构约束及构建选择证明的传播和消费边界，在保留原始事实与真实未知的前提下自动排除确定不适用的候选。

## Requirements

### Requirement: 必要架构约束必须独立于编译器宏值求解
Scanner SHALL 传播引用成立的必要架构条件，并与现有输入中的目标架构比较。它 MUST NOT 为此建立或假定编译器预定义宏、AVX2/RVV 特性可用性、工具链支持或真实构建结果。宏值未知 SHALL 与必要架构条件可证明不相容分开处理；目标与必要条件相容 MUST NOT 单独证明引用可达或构建成功。

#### Scenario: 间接 AVX2 项目宏包裹 cpuid
- **WHEN** 目标为 riscv64，完整相关来源证明 VECTORCALC_TARGET_AVX2 只能在 `defined(__x86_64__) && defined(__AVX2__)` 路径定义，cpuid 受 `defined(VECTORCALC_TARGET_AVX2)` 守卫
- **THEN** SHALL 依据必要 x86_64 条件与目标架构不相容将该 occurrence 判为 inactive，退出候选并保留原始事实
- **AND** MUST NOT 假定 __AVX2__、__riscv_v_intrinsic 或 __riscv 的实际定义性，也不得伪造编译器宏证据

#### Scenario: 相容目标及特性仍未知
- **WHEN** 目标为 x86_64，但上述引用仍依赖未知 AVX2 特性条件
- **THEN** SHALL 表达未被架构约束排除，保留实际未知，不仅凭架构匹配输出 selected 或编译可用

#### Scenario: 原结构仅包含已识别头且项目宏来源范围明确
- **WHEN** 原 vectorcalc 的项目头已按适用目录解析，未展开头均符合已知头策略，无相关覆盖/未解析输入，目标为 riscv64
- **THEN** SHALL 在声明的已提供输入范围内追踪 VECTORCALC_TARGET_AVX2 的 x86 条件定义，将对应 cpuid 判为 inactive 并退出候选
- **AND** MUST NOT 删除标准头、额外注入 undef 或编译器宏值来构造成功，SHALL 保留范围约定而不宣称真实构建成功

#### Scenario: 缺失第三方头可能增加项目宏来源
- **WHEN** 条件定义前后存在可能影响该宏的缺失 vendor_config.h，或已提供构建输入存在相关未知覆盖
- **THEN** SHALL 保留 unknown/partial 和具体输入缺口，不因没有看到额外定义而排除 cpuid

#### Scenario: 合取与析取不等价
- **WHEN** 目标为 riscv64，引用条件分别为 x86 必要条件与未知条件的合取、析取
- **THEN** 合取的架构冲突 SHALL 可独立用于排除，析取 SHALL 保留未知；非 x86 MUST NOT 被等同于 riscv64

#### Scenario: 未知目标或超限
- **WHEN** 目标身份未知，或条件替代超过每使用实例 64 个、公式归一化超过 4096 节点
- **THEN** SHALL 保留相关候选与稳定原因，超限记录实际量和上限，不把未遍历路径视为已排除

### Requirement: 分支选择必须闭合到每个实际源码引用
Scanner SHALL 将宏状态、完整条件及祖先守卫的求值结果绑定到具体 intrinsic、向量类型、内联汇编和受支持宏包装终端的 occurrence，并经 Analyzer、Detector、Classifier、Projector 全链消费。已有完整本地排除证明 MUST NOT 因没有 recipe、编译数据库或函数式宏调用而丢失；名称相似、AI DONE、兄弟替代分支或文件归属本身 MUST NOT 充当排除证明。

#### Scenario: 本地明确宏控制 else
- **WHEN** 无编译数据库的源码无条件定义 USE_RVV=1，未发生相关失效/覆盖，AVX 引用位于 `#if defined(USE_RVV)` 的 else
- **THEN** 完整扫描结果 SHALL 将该引用判为 inactive、actionable=false、blocking=false，并给出定义到条件再到引用的证明
- **AND** 普通 intrinsic、向量类型和汇编 SHALL 使用相同的守卫语义

#### Scenario: 明确目标宏来自 CMake
- **WHEN** 完整 CMake usage 路径将 USE_RVV=1 传给当前 target/TU，源码中的 AVX 处于对应 else
- **THEN** SHALL 闭合参数、source membership、宏使用点、条件和引用的排除证明
- **AND** 不适用该宏的另一 target MUST NOT 继承此结论

#### Scenario: 真实活动的引用
- **WHEN** 反向条件或显式取消定义使 AVX 引用在当前适用配置可达
- **THEN** SHALL 保留依赖并按既有风险规则分类，不因为工程含 RVV 分支而隐藏它

### Requirement: 排除证明必须遵守作用身份和完整性边界
Scanner SHALL 以 TU、configuration、target 使用实例、include 路径、定义顺序和引用位置隔离证明，区分定义存在性与值、显式未定义与未知。所有适用路径均有完整排除证明时才允许合并为 inactive；任何可能活动且未排除的适用配置 MUST NOT 被另一配置的证明覆盖。

#### Scenario: 同一文件在两个 target 使用
- **WHEN** 一 target 定义 USE_RVV，另一 target 未提供其定义性或明确取消定义
- **THEN** SHALL 保留不同配置的状态及来源，不能把整个符号都标为 inactive

#### Scenario: 定义值为零和首次匹配
- **WHEN** FEATURE 已明确定义为 0，且存在 defined、数值测试、嵌套 if/elif/else
- **THEN** SHALL 按定义性、三值运算和 first-match 区分可行路径，保留所有祖先条件
- **AND** 未知归属名称、库宏与编译器宏不得按缺省 0 推断；已识别项目宏仅可在明确的已提供输入范围内追踪无额外定义路径，不伪造显式 undef

### Requirement: 分支证明必须有界且通过独立验收
新增分支证明 SHALL 复用按 TU/configuration 建立的索引，不逐 Finding 全项目重扫；保留既有事件、关系、include 和源码链预算，新增 CMake 每配置单元可行状态上限为 64。超限 SHALL 保留原事实、计数及稳定原因，并停止输出依赖不完整证明的安全结论。实现 SHALL 有隔离单元映射，整体、每个受影响模块及适用独立子集行/分支覆盖率均至少 90%，不得减少统计范围。

#### Scenario: 达到路径或事件上限
- **WHEN** 分支组合、include 或关系生成超过对应硬上限
- **THEN** SHALL 有界返回 unknown/partial 并记录实际使用量与上限，不把截断当未命中或 inactive

#### Scenario: 完整默认入口与规模回归
- **WHEN** 从核对的当前候选 Git tree 构建并执行独立测试容器
- **THEN** SHALL 通过默认全量与全部子门禁、自包含至少 800 引用规模回归和正反例全链测试，并导出实际报告
- **AND** SHALL 在独立本地 Compose 完成全部默认服务构建、一次 up --wait、健康/日志与代表性消费流程验证，不使用真实部署数据

### Requirement: 常见非缺陷事实必须按完整来源消解且保留真正未知
Scanner SHALL 将条件表达式纳入引用级架构证明，识别明确匹配目标的 RISC-V march 参数意图，并连接同配置 CMake 测试注册与源码角色。所有降级 SHALL 保留证据，MUST NOT 假定编译器特性支持、测试通过或源码覆盖。

#### Scenario: RVV else 内 AVX 仍为候选
- **WHEN** RVV 特性未知且 AVX 仅位于其 else，前面另有 #error
- **THEN** SHALL 保留 AVX 候选，不通过 #error 推断 RVV 必定可用或消除分支

#### Scenario: 间接守卫自身与内部引用一致
- **WHEN** 条件宏所有适用来源均证明必要 x86 条件与目标不相容
- **THEN** 条件表达式 SHALL 同样退出候选并保留无自环证明；任一覆盖或未知配置 SHALL 阻止全局排除

#### Scenario: 匹配目标的 march 参数
- **WHEN** 完整选中参数 -march=rv64gcv 明确表达当前 riscv64 目标
- **THEN** SHALL 不输出 x86 依赖候选，保留参数与来源及双语说明；MUST NOT 推断扩展支持

#### Scenario: 不完整或不匹配参数
- **WHEN** 参数动态、值不支持识别、目标未知或位宽不匹配
- **THEN** SHALL 保留原有保守判断，不按前缀模糊过滤任意参数

#### Scenario: 明确注册的测试源码
- **WHEN** 同配置内 enable_testing 和 add_test 的完整注册指向唯一 add_executable，且该目标包含测试源文件
- **THEN** SHALL 关联角色与注册证据，不再产生仅基于路径的 test_selection_unknown；测试执行和覆盖仍未验证

#### Scenario: 缺失冲突和跨配置测试注册
- **WHEN** 注册缺失、冲突、未知或只存在于另一配置
- **THEN** SHALL 保留相关未知，不能靠目标或文件名字猜测注册

#### Scenario: 目标 ABI 意图与普通测试编译参数
- **WHEN** 当前目标为 riscv64/riscv32，显式选中的 ABI 分别属于 lp64/lp64f/lp64d 或 ilp32/ilp32f/ilp32d/ilp32e
- **THEN** 系统将该参数作为目标架构意图信息保留，不据此宣称编译器接受、ABI 兼容或生成任何宏
- **AND** 动态、未知、畸形或目标不匹配的参数继续保留原判断
- **AND** 注册测试中的通用编译参数若无 x86 知识或形状，不因选择关系未知单独产生迁移候选；原始关系、实际 x86 依赖及源码/覆盖缺口继续保留
