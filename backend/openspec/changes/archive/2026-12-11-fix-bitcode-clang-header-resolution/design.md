## Context

本文路径均相对 backend 根。现有 `src/main/resources/bitcode/produce_bitcode.py` 的 `implicit_includes()` 使用原编译器 `-E -x <language> - -v` 探测目录，并将所有结果作为 `-isystem` 注入锁定 Clang。探测缓存仅按 compiler/language 区分，没有包含 target、sysroot、工作目录或搜索控制参数；`normalized_entry()` 的身份也没有固定这组自动补充的有效语义。

已读取的一份历史构建 manifest 表明：GCC 12/openEuler 主构建成功；5 个 BC record 中 3 produced、2 failed。`vectorcalc.cpp` 的报错链指向 GCC 12 的 `immintrin.h`、`waitpkgintrin.h` 和 `hresetintrin.h`，分别出现 builtin 签名不匹配或未定义；原始 compile entry 没有显式 GCC 私有头目录。另一失败是 CMake ABI 探测文件越界；用户于 2026-12-10 补充授权筛选这类非项目输入。

独立本地容器使用 Clang 21 和 GCC 13 头进行了最小 AVX2 对照：默认搜索成功，追加 GCC 私有 include 后失败，优先 Clang resource include 后成功。此证据支持机制定位，不是对原 openEuler 工程的完整复验。

`Dockerfile` 已把锁定 LLVM bundle 的 `lib/clang/21` 纳入打包。`RemoteBitcodeToolchainManager` 的缓存/部署探测当前只检查可执行文件、标记、bundle 摘要和版本，尚未验证资源头。现有 Python 单元主要 mock 编译器和拼接参数，不能代替真实头选择验证。

## Goals / Non-Goals

**Goals:**

- 新生成 BC 的 Clang 内部头与受管编译器匹配，不被自动继承的 GCC 私有头遮蔽。
- 项目 include、宏、标准库、sysroot、语言和目标参数的语义保持可追溯；不能等价处理的显式冲突必须可解释失败。
- resource 校验、上下文探测、缓存、诊断和制品身份协同；成功须经 LLVM 校验。
- 保留主构建与 BC 独立状态、逐 TU 故障隔离及历史不可变性。

**Non-Goals:**

- 仅增加 C/C++ 的标准 CMake CompilerId/CompilerABI 筛选；不泛化删除 CMakeFiles、全部 TryCompile 或其他外部源码，不修改其他语言和 GCC 参数通用翻译。
- 不升级 LLVM/GCC、不改目标工程、不修改前端/工具源码或协议消费者源码。
- 不做远程操作或当前用户环境更新；运行级部署代码仅在独立本地 SSH 夹具中验证。

## Decisions

### 1. 以受管 Clang 的真实 resource 目录为依据

通过实际受管 executable 探测 `-print-resource-dir`，解析真实路径并验证位于对应受管工具链根内、目录可读且包含必要通用头和本工具链 x86 intrinsic 头。缓存命中与首次部署都验证，不仅检查版本字符串。针对搬迁后的 bundle 做真实预处理/编译探针，避免头目录仍指向镜像构建时路径。

受管目录缺失或越界视为无效缓存；按既有锁和原子发布机制最多进行正常重新部署并复验，失败给出 resource 原因。不修改系统头或系统编译器，不无限重装。只是命令中设置 `-resource-dir` 不等于解决搜索优先级，验收必须核对实际使用的 `immintrin.h` 来源。

替代方案：硬编码 `/usr/lib/llvm-21/...` 或只检查目录存在都不足以覆盖独立 bundle 部署，故不采用。

### 2. 为每个 TU 建立有来源标记的搜索计划

先展开 response file，在保留原始参数次序的前提下提取搜索相关上下文：语言、原编译器真实身份、工作目录、target/ABI、sysroot、GCC toolchain 选择、标准库选择及禁止默认搜索选项。使用兼容的探测参数查询原编译器与 Clang；不执行 shell 拼接或项目构建脚本。

正常路径让 Clang 使用自身 resource 和工具链识别；补充确实需要的原 C++ 标准库、平台配置头及系统路径。GCC 私有 include/include-fixed 须依据原编译器探测结果和真实安装边界识别，不通过任意路径包含 `gcc` 字符串来删除。后端自动补充的 GCC 私有头不得抢占 Clang resource；优先不注入不需要的私有目录，确有平台补充需要时使用经过真实测试的后置顺序。不能证明保持语义时失败诊断，不反复切换目录猜测成功。

项目显式 `-I`、`-iquote`、`-isystem`、`-idirafter` 及其顺序保留，不把项目同名头自动改为系统头。若显式路径导致实际选择 GCC intrinsic/private resource，与受管 Clang 冲突，报告显式冲突，不静默挪动用户目录。普通项目包装头保持原有引用语义；通过受控预处理/依赖轨迹验证内部头归属，不以同名头一概拒绝。

替代方案：删除所有 GCC 目录会破坏 libstdc++；对全部输入无条件前插 Clang include 会改变显式覆盖语义，均不采用。

### 3. 搜索控制选项是约束，不是待清理的噪声

| 选项/场景 | 处理约束 |
|---|---|
| `-nostdinc` | 不自动补回默认系统、标准库或 builtin 目录；依靠显式输入，缺失时报错 |
| `-nostdinc++` | 不自动补回 C++ 标准库；其他目录按 Clang 和原显式语义处理 |
| `-nobuiltininc` | 不自动注入 Clang builtin include；缺失由真实诊断表达 |
| 显式 `-resource-dir` | 与受管资源一致则保留；不匹配且不能验证兼容时拒绝该 TU，不悄悄覆盖 |
| `--sysroot` / `-isysroot`、target/ABI 选择 | 探测和重放使用同一有效上下文，不混入宿主默认目录；支持分离和等号形式 |
| `-stdlib` / GCC toolchain 选择 | 保留选择；无法找到所选库时明确失败，不自动更换 libc++/libstdc++ |
| 相对路径、response file、多次覆盖选项 | 按原工作目录解析，保留编译器的有效覆盖顺序及输入摘要 |

上述规则不扩展当前允许的架构或编译器集合，不绕过原有参数和路径校验。

### 4. 有效上下文进入缓存与新制品身份

搜索计划缓存至少包含原/受管编译器真实身份、resource 内容身份、语言、有效搜索参数、工作目录及本进程实际影响搜索的环境指纹。缓存仅在单次生产进程内使用，不能把原编译器路径字符串和语言相同误判为上下文相同。环境指纹不输出原值。

引入 `clang-resource-v1` 解析策略标识，将策略、可信工具链/resource 内容身份和有序有效搜索计划的摘要加入新规范化编译输入。当前 canonical helper 会排序数组，因此**先对保序计划作确定性序列化并计算摘要**，再纳入既有 digest，不能直接把搜索列表交给数组排序后丢失顺序语义。受管部署根以逻辑标识规范化；仅移动部署位置不改变语义身份，真实头内容/顺序/sysroot/策略变化应改变身份。

保持现行 schema、profile 与既有 canonical 算法，使用既有摘要字段表达变化；必要的策略标记只添加到后端可选安全 summary，先验证所有 Java/Python consumer 接受。不得为本轮修改工具协议。无法确认完整外部头依赖时保留原 provenance gap，不声称完整捕获全部系统头。

历史 artifact 不回写、不重新标记 READY。已发布同 build-run 制品继续按既有幂等规则读取，自动重试不能覆盖它；使用新构建运行评估新策略。可选策略标记缺失表示旧策略，而非历史数据损坏。

### 5. 诊断沿现有授权接口交付

见 [诊断与回归契约](contracts.md)。细分 resource 探测/完整性、上下文探测和显式冲突；无法确证根因的普通编译错误继续使用既有 TU 失败，不仅根据错误中出现 builtin 就武断归类。

复用 manifest record 的 `diagnostic.code/detail/detail_en/suggestion/suggestion_en` 和现有构建日志；不用新增前端接口。摘要保持 READY/PARTIAL/FAILED 及既有计数语义，混合 TU 失败的顶层 reason 可以继续为 TRANSLATION_UNIT_FAILED，具体原因在逐项诊断中表达。确定性冲突不盲目重编译，不使主构建成功事实变成失败。

只返回源码相对路径、阶段、编译器版本、目录类别及有界错误摘要；不得落盘完整环境、完整命令、私有目录或未经脱敏 stderr。补充 canary 验证，保留首个有效错误及截断标记，避免目前只取末尾错误掩盖起因。

### 6. 验收按真实性分层

- 默认独立单元：Java 工具链/制品服务与 Python 解析/缓存/诊断/身份；正常、边界、异常均有有效断言。
- 真实编译回归：固定 Clang 21.1.8；GCC 12 与 GCC 13 的内部头组合，含 AVX2、普通 C 和 C++ 标准库、特殊搜索上下文。只验证生成与 LLVM 可读性，不要求运行 AVX2 指令。
- 对 openEuler GCC 12 原环境的复验仅能使用本地独立镜像；若该发行版镜像不可获得，明确报告证据边界，通用 GCC 12 不能冒充原发行版复验。
- 完整 Compose：从仓库根构建全部默认服务并一次 `up -d --wait`，使用独立 project、网络、卷、端口与测试账号；本地 SSH 构建夹具验证真实主构建 → BC → 回收/存储/下载。混合失败场景仍 PARTIAL，历史不变。
- Java 默认 `clean verify` 和后端自有 Python 覆盖率分别验收整体及受影响模块行/分支至少 90%，不能用真实编译或 Compose 替代单元覆盖率。检查执行数据与报告缺失必失败；仅既有合理生成/第三方排除。

## Risks / Trade-offs

- [过滤 GCC 目录伤及标准库] → 分类依据、真实 C/C++ 回归和显式冲突诊断；不做路径子串删除。
- [探测与实际重放使用不同 sysroot 或语言] → 共用搜索上下文、缓存隔离及双上下文反例；失败不复用默认结果。
- [头校验开销增加] → 有界探测、进程内缓存；记录同上下文多 TU 的探测次数，禁止逐 TU 重复完整工具链检查。
- [显式覆盖不能同时保证等价与受管配套] → 失败并说明，避免通过成功编译掩盖语义变化。
- [本例另有 CMake 失败] → 回归以 AVX2 目标 record 为准，不把消除所有 PARTIAL 设为本轮验收目标；保留其他失败与计数。

## Migration Plan

1. 在独立本地资源完成测试和验证后交付后端代码及对接说明；本 change 不自动更新用户部署。
2. 后续部署新后端后，新构建使用新解析策略；运行时按既有机制检查受管缓存，不修改系统目录。实施过程不连接任何真实远程环境。
3. 历史构建、manifest 和 bundle 保持原字节；需要新结果时正常创建新构建，不自动重跑用户项目。
4. 回滚后端镜像不会修改已发布制品；旧策略再次执行可能重现问题，不能将回滚后的结果当成修复验收。

## Open Questions

无须用户先决定的范围问题。实施时需记录原 openEuler GCC 12 对应本地镜像的可用性、Clang 对不同工具链布局的实际搜索顺序，并以真实回归证据决定最小必要后置目录集合；缺失目标发行版证据必须明确披露，不能臆测通过。

## 2026-12-10 补充：CMake 探测计划筛选

- 在 TU 数量/时间预算和归一化之前分类。CompilerId 必须位于本项目 CMakeCache 对应构建树的 `CMakeFiles/<version>/CompilerIdC|CompilerIdCXX`，工作目录与源文件目录相同，文件名与语言匹配。
- CompilerABI 必须在该构建树的 `CMakeFiles/CMakeScratch/TryCompile-*` 或旧 `CMakeFiles/CMakeTmp` 工作目录执行，源文件与 CMakeCache 中 `CMAKE_ROOT/Modules/CMakeCCompilerABI.c` 或 `CMakeCXXCompilerABI.cpp` 精确对应，安装根不得属于项目源码树。
- CMakeCache 的 `CMAKE_HOME_DIRECTORY` 必须指向当前源码树内；限制元数据读取大小，拒绝源文件/缓存符号链接伪装。缺失、畸形、不可读及未能证实的记录继续进入原校验，外部项目源码仍报越界。
- 排除信息写入已有任务执行日志：`BITCODE_INPUT_EXCLUDED`、原始输入索引、文件 basename、稳定 reasonCode 与中英说明；不输出完整命令、秘密或私有绝对路径。日志沿用既有权限及留存。
- 排除项不计 planned/produced/failed/missing，不消耗 max-tu，不作为 skipped 制造 PARTIAL；其余失败保持真实分类。全是探测时计划为零，不能报告 READY，Java 沿用 NO_C_CPP_TRANSLATION_UNITS。
- 保留原始数据库与 raw SHA 供审计；manifest/schema/profile 不增加字段，最终 artifact identity 由真正项目计划决定。旧 build run 的幂等复用及历史字节保持不变。
Java 服务从生产器 stdout 解析排除事件，限制最多 1000 行、单行 1024 字符，仅允许四种探测 basename、匹配的原因码和非负 int 索引；重新生成中英日志，不直接记录远端自由文本。超出行数时明确记录截断。CMake 已清除 TryCompile 工作目录时仍可通过保留的缓存证实身份。
