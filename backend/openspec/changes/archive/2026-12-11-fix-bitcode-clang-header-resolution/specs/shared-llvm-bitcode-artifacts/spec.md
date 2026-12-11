## ADDED Requirements

### Requirement: BC 生产必须校验受管 Clang 的配套资源头
后端 SHALL 根据实际受管 Clang 动态确定 resource directory，校验真实路径边界、必需配套头及对应工具链身份。缓存复用和新部署 SHALL 使用一致校验；MUST NOT 仅凭 executable、版本或缓存标记认定资源完整，不得写死宿主机版本目录或退回 GCC 私有头冒充配套资源。

#### Scenario: 缓存标记有效但资源损坏
- **WHEN** 工具链标记和版本正确但资源头缺失、不可读或解析到受管根外
- **THEN** SHALL 拒绝该缓存并按既有受控机制部署和复验，最终不可用时返回明确资源诊断，不修改远端系统编译器，不无限重装

#### Scenario: bundle 部署路径变化
- **WHEN** 同一锁定 bundle 部署至新的受控目录
- **THEN** SHALL 在实际位置探测并验证配套头，真实编译使用该资源而非镜像构建期路径

### Requirement: 自动补充头目录不得使 Clang 使用 GCC 私有 intrinsic
BC 生产器 SHALL 区分原编译器自动发现的私有头、标准库头、系统头及项目显式目录。自动补充的 GCC 私有目录 MUST NOT 遮蔽匹配 Clang 的资源头；同时 SHALL 保留实际所需 libstdc++、系统与项目语义，不按路径子串任意删除目录。

#### Scenario: GCC 构建的 AVX2 源码重放
- **WHEN** 原 GCC 编译成功的 TU 引用 immintrin.h，原 entry 没有显式冲突覆盖而原隐式搜索包含 GCC intrinsic
- **THEN** SHALL 使用受管 Clang 对应的 intrinsic 实现生成 BC，保留架构参数，并验证输出存在、非空及 LLVM 可读；不得以去掉 intrinsic 或编译错误换取成功

#### Scenario: 同时使用 C++ 标准库
- **WHEN** TU 同时引用 C++ 标准库、平台配置头和项目头
- **THEN** SHALL 保留所选标准库与有效搜索语义，不能为避免 GCC intrinsic 而删除全部 GCC 关联路径或改用另一标准库

#### Scenario: 项目显式头目录覆盖
- **WHEN** 原编译命令含项目同名包装头或显式私有目录
- **THEN** SHALL 保留显式 include 次序和相对路径语义；确证与受管资源冲突且无法等价重放时返回显式冲突诊断，不静默抢占项目头

### Requirement: 头解析必须尊重每个 TU 的搜索控制和上下文
后端 SHALL 以展开 response file 后的有效语言、target/ABI、sysroot、标准库、工具链选择、工作目录及头搜索控制选项解析搜索计划。MUST NOT 将不同上下文的探测结果混用，不得删除未知语义参数或补回被显式禁用的默认目录。

#### Scenario: 禁用默认目录
- **WHEN** entry 包含 nostdinc、nostdinc++ 或 nobuiltininc
- **THEN** SHALL 分别遵守该选项的搜索约束；输入可由显式目录满足时正常处理，缺失时明确失败，不自动恢复被禁止类别

#### Scenario: 显式 resource 与 sysroot
- **WHEN** entry 指定 resource-dir、sysroot、target 或标准库选择
- **THEN** SHALL 校验实际选择，匹配且受支持时保留；不匹配资源或所选库不可用时明确失败，不静默替换或从宿主默认环境补齐

#### Scenario: 同编译器不同搜索上下文
- **WHEN** 两个 TU 的编译器字符串与语言相同但 sysroot、工作目录、有效搜索参数或相关环境不同
- **THEN** SHALL 隔离探测缓存并使用各自计划；等价上下文 SHALL 有界复用，不能逐 TU 重复无界工具链探测

### Requirement: 头解析策略必须参与新 BC 身份且保持历史不可变
后端 SHALL 将解析策略版本、可信资源身份和有序有效搜索计划的摘要纳入新 BC 规范化输入身份。SHALL 保留既有 schema/profile/canonical 验证与消费者兼容性；原始编译数据库摘要、历史 manifest 和 bundle 不得被修改，不能仅因策略升级覆盖已发布同 run 制品。

#### Scenario: 顺序与部署位置
- **WHEN** 仅部署根变化或有效头顺序、资源内容、sysroot、策略发生变化
- **THEN** SHALL 前者在语义等价时保持身份，后者改变对应语义摘要；不得被 canonical 数组排序抹去搜索顺序差异，摘要不得泄露路径或秘密

#### Scenario: 历史读取和新运行
- **WHEN** 旧制品被读取、同 run 重试或用户新建构建
- **THEN** SHALL 保留旧字节及既有幂等行为，新运行采用新策略；缺少新可选策略标记只表示历史策略，不作为损坏证据

### Requirement: 头解析失败必须可诊断并保持主构建和其他 TU 的真实状态
后端 SHALL 沿用既有授权日志、bitcode 摘要及逐 record diagnostic，提供资源探测/资源无效/搜索探测/显式冲突等可区分原因和双语恢复说明。错误采集、落盘和返回 SHALL 有界且脱敏，不能泄露完整命令、环境值或私有绝对路径；MUST NOT 将未经确认的编译错误统一推断为头冲突。

#### Scenario: 单 TU 冲突但其他 TU 可用
- **WHEN** 一个 TU 的搜索配置冲突，其他 TU 可正常生成
- **THEN** SHALL 保留失败身份和计数，继续处理其他 TU，按现有规则发布 PARTIAL，主构建状态保持由真实构建结果决定

#### Scenario: 长错误和敏感上下文
- **WHEN** 编译器输出长错误、绝对路径或带秘密的宏/环境片段
- **THEN** SHALL 在落盘前脱敏并限制长度，保留有意义的初始错误和截断事实，提供中文和英文说明，不保存完整秘密上下文

#### Scenario: 仍存在无关失败
- **WHEN** AVX2 头问题已修复但同次记录仍有未经证实为探测的外部源码或其他原有失败
- **THEN** SHALL 保持这些记录的原分类、计数与 PARTIAL/FAILED 规则，不因文件同名或位于 CMakeFiles 就删除真实失败或伪造 READY

### Requirement: Clang 头修复必须通过真实编译和独立质量验收
实施 SHALL 在独立本地 Docker 验证固定 Clang 与 GCC 12/13 头环境、真实 AVX2 和 C/C++ 标准库、搜索控制和异常矩阵；Java 与后端自有 Python 的整体及受影响模块行/分支覆盖率 SHALL 各至少 90%，纳入未加载自有源码。完整 Compose 验收 SHALL 使用独立本地资源，不连接真实远程或当前用户测试环境。

#### Scenario: 真实头选择回归
- **WHEN** 执行固定 AVX2 反例和修复后编译
- **THEN** SHALL 证明原错误可复现、修复后实际使用 Clang 配套头且 BC 校验成功，并验证普通 C/C++ 标准库未退化；未复验的发行版不得宣称通过

#### Scenario: 覆盖率或报告缺失
- **WHEN** 单元失败、任一覆盖率未达标、执行数据/XML/Python 报告缺失或环境阻塞
- **THEN** SHALL 保持验收未完成，记录真实原因，不缩小统计范围、不用集成或旧报告替代

#### Scenario: 本地端到端与清理
- **WHEN** 默认服务从根目录完整构建并一次 up -d --wait 成功
- **THEN** SHALL 在专用本地 SSH 夹具验证主构建、BC 回收/存储/读取、部分失败和历史不变，并保留健康/业务证据；最终只清理本次临时容器、网络、卷和无用镜像

### Requirement: 已证实的 CMake 编译器探测必须排除在项目 bitcode 计划之外
后端 SHALL 使用当前项目 CMakeCache、标准工作目录和文件身份联合识别 C/C++ CompilerId 与 CompilerABI。MUST NOT 仅按 basename、外部路径或 CMakeFiles 全目录过滤。排除记录 SHALL 保留原输入索引、稳定原因码及双语说明的授权任务日志，不改变原始数据库和历史制品。

#### Scenario: 同时采集业务源码和标准探测
- **WHEN** Bear 捕获 CMake 配置及编译，包含已证实的探测和业务 TU
- **THEN** SHALL 在预算和计划之前排除探测，只由业务 TU 的真实结果决定 READY/PARTIAL/FAILED；日志不泄漏绝对路径或命令

#### Scenario: 身份不能证实或项目自有同名文件
- **WHEN** 缓存缺失/不可读、工作目录不符、源文件为符号链接或项目包含同名普通源码
- **THEN** SHALL 保留记录进入原有归一化和路径检查，不能漏报真实失败

#### Scenario: 输入只有探测记录
- **WHEN** 所有 C/C++ 候选均被证实为 CMake 探测
- **THEN** SHALL 产生零项目计划，沿用无 C/C++ 翻译单元的不可用结果，不伪造 READY