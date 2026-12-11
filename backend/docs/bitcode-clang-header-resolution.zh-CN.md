# Bitcode 重放的 Clang 头文件解析

本修复仅影响后端新生成的共享 LLVM bitcode。主构建仍使用项目原编译器，BC 重放仍使用锁定的 LLVM 21.1.8；不替换业务源码、编译器版本或标准库选择。

## 原因和行为

旧实现把 GCC 探测到的全部隐式目录作为 `-isystem` 传入 Clang。GCC 私有 `include` 中的 `immintrin.h` 因而可能抢在 Clang resource headers 之前被使用，引发 builtin 未定义或签名不一致。

新实现动态查询受管 Clang 的 `-print-resource-dir`，校验真实目录边界及配套头。缓存命中和部署临时目录都校验；缓存无效时沿既有锁及原子发布流程重新部署一次，再次失败明确返回，不修改系统编译器。

每个 TU 以展开 response file 后的有效语言、搜索参数、目标/ABI、sysroot、工作目录和相关环境指纹建立进程内计划。GCC 私有目录依据原编译器 `-print-file-name` 定位，不用路径中的 `gcc` 字符串猜测。对 C/C++ 搜索目录作差分，保留原 GCC 选定的 C++ 标准库；其余必要补充目录使用后置搜索，不自动让 GCC intrinsic 覆盖 Clang resource。

项目显式 `-I`、`-iquote`、`-isystem`、`-idirafter` 保持次序；实际预处理轨迹进入 GCC 私有头时报告冲突，项目同名包装头及 `include_next` 可以继续使用。`-nostdinc`、`-nostdinc++`、`-nobuiltininc` 不会被自动补目录绕过。显式 resource 必须匹配受管资源；显式标准库/target/toolchain 选择交给对应 Clang driver 处理，不用另一套 GCC 默认库补齐。

## 诊断与接口

既有构建、任务日志、manifest 和归档下载接口不变。逐条诊断沿用 `code/detail/detail_en/suggestion/suggestion_en`：

| 原因码 | 含义 | 恢复方向 |
|---|---|---|
| `CLANG_RESOURCE_PROBE_FAILED` | 无法查询受管 resource | 检查受管 executable 是否可运行 |
| `CLANG_RESOURCE_INVALID` | 配套头缺失、不可读或越界 | 修复/重新部署匹配工具链 |
| `HEADER_SEARCH_PROBE_FAILED` | 当前上下文搜索探测失败 | 核对 sysroot、库及参数 |
| `HEADER_SEARCH_CONFLICT` | 显式资源或实际私有头与 Clang 冲突 | 检查显式覆盖配置 |

普通未知编译错误继续按 `TRANSLATION_UNIT_FAILED` 表达，不因出现 builtin 字样就断言是头冲突。stdout/stderr 独立有界采集，诊断保留首个有效错误、脱敏和截断说明，不保存完整命令、环境值或私有绝对路径。

新生成制品的安全 artifact summary 增加 `headerResolutionPolicyVersion=clang-resource-v1`。策略、资源内容和保序搜索计划摘要进入规范化输入身份；schema/profile 和现有 canonical 算法保持不变。仅移动受管部署根不改变语义身份。

## 历史和失败范围

历史 manifest/bundle 不改写，同一 build-run 已发布的制品继续按既有幂等逻辑读取。应正常新建构建验证新策略，旧 summary 没有策略标记不代表损坏。

主构建成功与 BC 成败独立。一个 TU 失败仍保留原记录、诊断和计数，其他 TU 继续处理；有可用 BC 的混合结果仍为 `PARTIAL`。经 CMakeCache、标准工作目录和源文件身份共同证实的 C/C++ CompilerId/CompilerABI 探测记录不计入项目 TU 分母，排除原因写入 BITCODE_INPUT_EXCLUDED 双语任务日志。项目同名文件或无法证实的外部记录继续保留校验；本修复不承诺消除所有 BC 失败。

## 本地回归

`src/test/python/test_bitcode_header_resolution.py` 与原 producer/pipeline 单元覆盖解析、缓存、身份、诊断和故障隔离。真实编译用 `src/test/fixtures/bitcode-headers/test_real_headers.py`，在专用容器内执行：

```sh
cd /workspace/backend
python3 -m pytest -q src/test/fixtures/bitcode-headers/test_real_headers.py
```

夹具需要 GCC 12/13、Python pytest，以及待验收后端镜像中的锁定 LLVM bundle。测试把 bundle 解包到临时目录，不读写已有远程部署。包含 AVX2 旧行为反例、C/C++ 标准库版本断言、显式包装头、禁用搜索、sysroot、搬迁身份、资源损坏和 CMake 越界混合结果。

本次使用 Ubuntu GCC 12.4.0/13.3.0，不等于复验原 openEuler GCC 12.3.1。完整 Docker 单元、90% 行/分支门禁、Compose 与清理证据见本 change 的 `verification.md`；真实编译不能替代单元覆盖率。
