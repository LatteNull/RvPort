# 头文件解析诊断与回归契约

## 交付与状态

沿用既有 build-run bitcode 摘要、任务日志、manifest 和 artifact 下载接口；不增加 URL，不要求前端更改。新增安全 summary 标记 `headerResolutionPolicyVersion=clang-resource-v1` 用于新制品溯源，缺省表示历史策略，不作为删除历史的理由。只有实际采用该策略的结果才能写入该标记。

逐 record 继续使用原有 diagnostic 字段，面向用户的解释和建议同时有中文、英文。新增代码须验证 schema 2.1 与 Java/Python 消费者兼容，不改动工具源码；旧 schema 2.0/2.1 可读性不退化。

| 建议稳定原因码 | 阶段 | 中文解释语义 | 英文解释语义 |
|---|---|---|---|
| CLANG_RESOURCE_PROBE_FAILED | 工具链准备/头解析 | 无法确定受管 Clang 配套头目录 | Cannot resolve the managed Clang resource directory |
| CLANG_RESOURCE_INVALID | 工具链准备/头解析 | 配套头缺失、不可读或超出受管边界 | Managed Clang resource headers are missing, unreadable, or outside the managed boundary |
| HEADER_SEARCH_PROBE_FAILED | TU 上下文探测 | 无法确定当前编译上下文的头搜索路径 | Cannot resolve header search paths for this compile context |
| HEADER_SEARCH_CONFLICT | TU 头解析 | 显式搜索配置与受管 Clang 配套头冲突 | Explicit header search settings conflict with the managed Clang resource headers |

建议说明恢复动作：检查对应工具链缓存、补齐匹配资源、核对当前 sysroot/标准库/显式配置；不能统一只写“重试”。真实代码以实施时统一枚举为准，但四种原因不能全部吞并为 INTERNAL_ERROR。

TU 失败保留 record、原语言/源码/编译身份和失败计数，不引用无效 BC。环境级资源不可用按既有工具链失败返回；主构建状态由真实构建结果决定。不要将所有头文件不存在都分类为 resource 缺失，项目或标准库头缺失仍按其实际类别解释。

## 必测矩阵

| 编号 | 输入/操作 | 必须验证 |
|---|---|---|
| H01 | Clang 21.1.8 + 原 GCC 隐式私有目录 + AVX2 intrinsic | 修复前可复现；修复后实际选用 Clang intrinsic，BC 经 llvm-dis 验证 |
| H02 | GCC 12、GCC 13 不同目录布局 | 不写死发行版路径；分别记录工具链身份，不能声称未测试版本通过 |
| H03 | C 标准头，C++ vector/string/stdexcept 等标准库 | 保留系统和 libstdc++ 配置头，不能只让裸 intrinsic 样例通过 |
| H04 | 项目同名包装头、显式 I/iquote/isystem/idirafter | 保留显式顺序和内容语义，不任意重排；确认冲突时可解释失败 |
| H05 | nostdinc/nostdinc++/nobuiltininc 的正反例 | 不偷偷补回被禁用目录；纯显式可满足的输入正常生成 |
| H06 | 显式 resource-dir 匹配/不匹配、选定标准库不可用 | 匹配可用，冲突/缺失明确失败，不静默替换 |
| H07 | 两组 sysroot、target/ABI、相对路径及 response file | 正确上下文隔离；不使用另一组缓存或宿主路径填空 |
| H08 | 资源目录缺失、标记有效但头损坏、目录越界及 bundle 搬迁 | 缓存不误命中；受控部署复验；最终失败不污染系统工具链 |
| H09 | 探测超时、非零、输出畸形、异常/未知编译选项 | 有界失败、明确诊断、无盲重试，不删未知语义参数 |
| H10 | 同内容不同部署根、不同头顺序/策略/内容 | 前者身份稳定，后者身份变化；不修改原 canonical 算法或历史字节 |
| H11 | 敏感路径、带秘密的宏/环境、超长多行 stderr canary | 返回和落盘内容脱敏且有界，保留有效起因与双语解释 |
| H12 | 业务 TU 成功 + 一条其他真实失败/未证实为探测的 CMake 同名外部文件 | AVX2 修复不掩盖另一失败，PARTIAL 及分母规则保持现状 |
| H13 | 旧 artifact 读取/下载、同 run 重试、新 run 生成 | 旧字节不变、不覆盖；新 run 真实使用新策略 |
| H14 | 多个相同搜索上下文 TU | 有效缓存复用；记录探测次数，避免无界重复探测 |

H01–H03 必须含真实编译；H04–H08 至少用真实受管 bundle 和可控文件系统覆盖关键搜索语义，异常边界同时使用独立单元。生产工具不支持的 target 只验证拒绝或隔离行为，不宣称本轮新增架构能力。

## 验收证据

记录候选源码 tree、固定镜像与工具链版本、实际命令、输入摘要、退出码、选中头的受控来源类别、BC 校验、单元与覆盖率报告、Compose 健康/业务记录及清理记录。真实路径只保存在私有验收目录，不提交日志、凭据或运行数据。

验收分别列出 Java BUNDLE/受影响 PACKAGE 与后端自有 Python 整体/producer 模块的 LINE/BRANCH，均至少 90%；纳入未加载自有源码。不以旧记录、集成覆盖率或缩小统计范围替代默认门禁。

## 补充筛选验收（2026-12-10）

H15：真实 C/C++ CMake+Bear 输入包含 ID/ABI 探测时，仅业务源码进入计划并生成 READY；排除日志双语、可追溯。H16：项目同名文件、未知外部路径、缺失/不匹配缓存、符号链接、超大缓存均不能错误排除。H17：全探测输入、预算计数、raw SHA 与最终计划身份、真实失败保留及历史制品不变。
