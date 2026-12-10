# 引用级分支选择与结果解释

本说明适用于 `fix-branch-selection-proof-propagation`。分析仍是静态分析，不执行工程，不证明 RISC-V 编译、链接或测试通过。

## 可以证明什么

源码的有序宏会话将显式定义、取消定义、条件与普通 intrinsic、向量类型和内联汇编引用连接起来。没有 recipe 或编译数据库，也可以证明如下 else 引用不活动：

```cpp
#define USE_RVV 1
#if USE_RVV
// 当前局部实现
#else
// 此处的 AVX 引用静态排除
#endif
```

`defined(FEATURE)` 与 `FEATURE` 的数值真假不同：`FEATURE=0` 仍是已定义。支持的对象别名、elif/else、嵌套守卫和完整本地头按顺序处理；未知分支合流保留相同宏值，并在独立约束域保留有界的条件来源。

### 必要架构条件与条件宏

`architecture-constraints-v1` 仅推导条件成立所需的架构范围。例如 `defined(__x86_64__) && defined(__AVX2__)` 成立需要 x86_64；在目标 riscv64 下可以排除此路径，但不会推导 `__AVX2__` 的实际值，也不声称工具链支持 RVV。

条件定义可以传播到使用点，但必须覆盖初始状态和所有可能写入：

```cpp
#undef PROJECT_AVX
#if defined(__x86_64__) && defined(__AVX2__)
#define PROJECT_AVX 1
#endif
#if defined(PROJECT_AVX)
// 来源闭合时，riscv64 下可排除这里的 x86 指令。
#endif
```

项目宏在已提供源码和适用构建输入内追踪来源。上例也允许省略开头的 `#undef`：有项目定义来源且没有相关输入缺口时，不凭空增加未提供的外部定义。初始边界没有 Evidence ID，不伪造 `#undef`。编译器、库或保留名称不采用这一边界。实际外部 `-D`、未知参数、响应文件、强制 include、缺失第三方头仍阻止来源闭合。

初始范围只纳入具有项目定义来源的全大写普通标识符；实现保留名称、标准库名称/前缀及无法可靠区分库函数宏的小写/混合大小写名称保持初始未知。后续实际 define/undef 仍按序处理这些名称，不丢弃显式事实。

### 已知头策略 `known-header-scope-v1`

标准头采用 `normalization/known_headers.py` 中版本化的 C/C++ 精确名称清单，包括 `cstddef`、`cstdint`、`stdexcept` 和对应 C 头；不以 basename、相似名称或“常见头”泛化。名称范围来自 C/C++ 标准库头分类，包含历史头和已列出的新标准头，但不保证目标实现提供该头。架构头复用现有 GCC/Clang x86 生成知识的 `headers` 分类，另列 RVV 的 `riscv_vector.h`；生成资产不修改、不下载 SDK。

先按当前 TU/target 的适用搜索路径找项目同名文件。项目中的无后缀标准头名称也纳入解析，例如 `include/cstdint`；实际定义与未知 include 均生效。无法访问、越界、排除或未收集的同名文件，以及更高优先级的未知搜索目录，不能回退为标准头。引号与尖括号仍沿用各自搜索顺序，不扫描宿主系统目录。

只有完成项目搜索、没有覆盖文件时，已知标准/架构头才跳过内部展开，保留项目宏来源。这不表示头文件内部没有任何宏，也不说明编译器支持 AVX/RVV。无保护的 `#include <immintrin.h>` 仍是风险候选；缺失 `vendor_config.h`、生成头或动态 include 仍产生未知副作用。原 vectorcalc 保留全部头、12–18 行条件定义和 63–65 行 cpuid：已知头且无相关覆盖时，RISC-V 下可作范围内排除；缺失第三方头或实际覆盖时继续保留候选。

显式覆盖、混合 target、来源缺失和未知副作用优先于宏名称的架构含义。每个宏最多保留 64 个归一化来源替代，单次表达式最多 4096 个公式节点，超限产生稳定诊断并保留未知，不通过丢弃可能路径获得排除结论。

证明身份包含源码证据、翻译单元、目标架构、构建使用点及 include 访问实例。相同源码分别被两个 target 使用时，不能将其中一个 target 的 inactive 推广到另一个。全部适用实例都被完整证明排除才给出 inactive；至少一个活动或未知实例仍保留可处理条目。显式宏值优先于宏名的架构形态推测。

## 仍然未知的输入

- 未看到定义不等于宏明确未定义；没有可信输入时，`__riscv_v_intrinsic` 等特性宏保持未知。目标架构和 `-march` 不自动生成编译器预定义宏。
- 未识别、缺失第三方或越界 include 可能改变宏；已知头仅适用上述有界策略。后续支配性的 define/undef 可恢复对应宏；与该宏无关的常量条件仍可证明。
- include 循环、深度/访问预算、宏事件或分支预算耗尽时保守处理，未遍历配置不能被宣称安全。普通分支深度上限 32，宏事件上限 100000，引用关系预算 100000；既有 include 和证据链预算继续生效。
- CMake option/cache 默认值不是外部配置事实。未知选项可能触发 FATAL_ERROR 时保留“可能拒绝”，在仍可继续的路径内分析独立 CPU 选择。确定终止、未知副作用和所有路径终止不会生成安全排除证明。配置路径预算为 64，跨 include 累计；超限后记录 `cmake-path-budget` 并降为 unknown。

## 消费合同

默认 V2 和显式 V1 均保留原始命中、位置及知识来源，输出仍为 `scan-result.json`、`scan-report.html`、`scan.log`。V2 的 inactive 条目保留供审计，`conclusion.actionable=false`、`blocking=false`；不能用原始发现数当作待修复数量。既有筛选选项与 V1 映射不改变。

候选策略 `kb-candidate-v1` 将每条原始记录互斥归入 CANDIDATES、EXCLUDED、HINTS：只有一致的 inactive 且 actionable/blocking 都为 false 才明确排除；complete/info 且两个布尔值为 false 是纯提示；未知、缺失、非法或矛盾结论保留为候选。V2 `summary.extensions["org.rvport.kb-scanner.candidate-selection"]` 提供 raw、candidates、excluded、hints、uncertain、blocking 和 policyVersion；raw = candidates + excluded + hints。issues 使用候选数，严重级别分布仍描述原始事实。HTML 默认展开候选，排除和提示折叠但保留供审计；JSON 不删除或重排原始记录。后端消费应使用同一策略，不增加一轮知识库人工筛选。

V2 通过既有可选扩展 `fact.extensions["org.rvport.kb-scanner.branch-selection"]` 给出有界 `uses`、`totalUses`、`limit` 和 `truncated`；每项包括 configuration、selectionStatus、occurrenceIds、translationUnits、reasonCodes 及 description/description_en。同一源码的不同构建使用点分别出现在 occurrences 中。此扩展表示静态选择，不代表构建成功。既有宏实参扩展保持原语义。

通过架构约束完成排除的 uses 还包含可选 architectureConstraints，记录版本、目标架构、允许架构集合、条件证据 ID 及中英文原因。该证明与对应 occurrence 绑定，不可推广到其他配置。

`uses[].inputScopes` 保存 `policyVersion`、`mode=supplied-project-inputs`、`projectMacros` 及 `headers`。头记录包含原名称、类别、include 文件/行号、证据 ID、`projectSearch=matched/no-match/incomplete` 和双语说明；未知头不能只显示笼统的 missing_input。每个会话最多保留 128 个头记录，超限使证明失效。V1 通过 `trace.branchSelection` 承载同义可选扩展，HTML/log 同步展示输入范围，JSON 保留原始事实。

`source-branch-statically-excluded` 表示完整的引用排除证明；`source-branch-active-configuration` 表示显式活动配置阻止宏名启发式排除。宏失效诊断使用 `branch-selection.macro-include-unresolved` 等稳定 code，保留位置和证据引用。V2 公共 reasonCodes 沿用现有枚举，具体原因由 code 区分，不增加必填字段。

CMake 关系内部的 `cmake.possibleRejections` 和 `continuationStatus` 保留条件化来源；拒绝事件仍在证据和诊断中。静态结果始终保持 `compiled=false`、`testsExecuted=false`。新规则只影响新扫描，不回写历史报告，也不要求后端或前端同时改动。

## 验证入口

在仓库根执行；独立镜像、容器和卷不得与正在使用的部署共用：

```powershell
docker build --target kb-scanner-test -t rvport-kb-branch-proof-test:local -f tools/kb-scanner/Dockerfile.test .
docker volume create rvport-kb-branch-proof-reports
docker run --name rvport-kb-branch-proof-acceptance --network none --read-only --cap-drop ALL --security-opt no-new-privileges:true --cpus 2 --memory 2g --mount type=volume,source=rvport-kb-branch-proof-reports,target=/tmp rvport-kb-branch-proof-test:local
docker cp rvport-kb-branch-proof-acceptance:/tmp ./tools/kb-scanner/.migration-reports/branch-proof-export
```

默认入口运行整体及独立子集门禁，覆盖未加载的项目自有源码，行和分支均至少 90%；`tests/test_branch_selection_component.py` 是真实 CLI 合同层，不代替单元覆盖率。规模测试与独立 Compose 的实际命令、镜像、摘要和结果见本 change 的验收记录。不得将旧镜像结果当作当前源码验收。

规模比较使用 `tools/test_branch_selection_scale.py`。将已核对的旧版工具根目录只读挂载为 `/baseline/tools/kb-scanner`，在同一候选镜像依赖下运行（容器限制必须为 2 CPU、2 GiB）：

```powershell
docker run --name rvport-kb-branch-proof-scale --network none --read-only --cpus 2 --memory 2g --mount type=volume,source=rvport-kb-branch-proof-baseline,target=/baseline,readonly --mount type=volume,source=rvport-kb-branch-proof-reports,target=/tmp rvport-kb-branch-proof-test:local tools/test_branch_selection_scale.py --baseline-root /baseline/tools/kb-scanner --output /tmp/branch-scale-final
```

驱动分别检查 800 引用的本地守卫、多 TU/target 嵌套，以及四 TU 的条件别名/外部覆盖组合，各运行旧版和候选三次，保存每次报告、诊断、耗时与峰值内存。第三组的 400 条来源闭合引用应排除，另外 400 条因活动覆盖保留；发现数、配置状态、截断、内存或耗时不满足即失败。旧版使用已固定的源码快照导出，不连接用户运行目录。`tests/unit/test_branch_selection_scale.py` 对驱动的失败分支和断言独立测试，并纳入整体逐模块门禁。

### 项目头文件与不完整引用

CMake `target_include_directories` 的 PRIVATE/PUBLIC/INTERFACE 按目标和翻译单元传递。带引号的 include 先搜索当前文件目录，再搜索目标自身和链接继承的项目目录；尖括号形式只搜索已证明的目录。未知目录不被跳过，越界路径不读取；BEFORE/AFTER/SYSTEM 的优先级目前保留未知诊断。前端保存 includeSpelling，避免丢失引号语义。已知头按版本化范围策略处理；未识别系统头和目标特性宏仍保留证据缺口。

文件加入目标不等于文件内每一条预处理分支都会执行。匹配引用的分支为 unknown 时，类型、调用和汇编均不得仅凭文件成员关系标为确定阻断；已完整证明的 inactive 引用仍保留原始事实和来源。

## 条件候选、目标参数与测试角色

条件表达式自身与受保护引用使用同一套 TU/配置证明。仅当所有适用来源均与目标架构冲突时，条件候选才退出问题列表；明确外部覆盖、未知头与未知配置继续保留。条件节点和终端实例分开建图，避免自环。

`-march=rv32…/rv64…` 字面参数与当前目标位宽匹配、选择关系完整时，记录为目标架构信息提示，不再误称 x86 依赖。参数意图不代表 ISA 扩展合法性、编译器接受性或 ABI 支持；动态参数、未知和目标不匹配仍保守处理。

CMake 中完整的 `enable_testing → add_test → add_executable → source` 同配置关系用于确认测试角色；保留注册证据，不以路径名字猜测，也不将注册解释为测试执行、断言有效或覆盖充分。

`#if defined(VECTORCALC_TARGET_RVV)` 的普通 `#else` 不等价于明确 x86 守卫。RVV 特性未知时保留其中 AVX 候选，即使此前存在 `#error`；本轮没有增加 #error 终止推理或编译器支持假定。迁移实现可通过显式 `#elif defined(VECTORCALC_TARGET_AVX2)` 表达边界，由扫描器重新证明。

本轮完整夹具额外暴露同类参数：目标 RISC-V 的明确 ABI（riscv64 的 lp64/lp64f/lp64d；riscv32 的 ilp32/ilp32f/ilp32d/ilp32e）同样只记录参数意图，不验证 ABI 与 ISA/编译器兼容性。测试角色确认后，通用 `-g`、优化及覆盖率选项的未知选择关系保留在原始事实中，不凭这些关系新增 x86 迁移候选；有 x86 知识或形状、源码选择和测试覆盖缺口仍保留原有判定。